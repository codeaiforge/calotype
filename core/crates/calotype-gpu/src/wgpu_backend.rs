// SPDX-License-Identifier: Apache-2.0
//! wgpu (Vulkan, then GLES) implementation of [`Backend`].

use calotype_align::{AlignParams, TileOffsets};
use calotype_image::{BayerPlane, Plane, RawFrame};
use calotype_merge::{MergeParams, MergedRaw};
use rayon::prelude::*;
use std::time::Instant;
use wgpu::util::DeviceExt;

use crate::{
    AlignRun, Backend, CpuBackend, MAX_ALIGN_DIFF_PX, MAX_REL_ERROR, max_offset_diff,
    max_rel_error, self_test_burst,
};

pub struct WgpuBackend {
    device: wgpu::Device,
    queue: wgpu::Queue,
    info: wgpu::AdapterInfo,
    layout: wgpu::BindGroupLayout,
    warp: wgpu::ComputePipeline,
    accumulate: wgpu::ComputePipeline,
    normalize: wgpu::ComputePipeline,
    prepare: wgpu::ComputePipeline,
    unpack: wgpu::ComputePipeline,
    /// Uploads map storage buffers directly (MAPPABLE_PRIMARY_BUFFERS on shared memory).
    direct_upload: bool,
    down: wgpu::ComputePipeline,
    level: wgpu::ComputePipeline,
    median: wgpu::ComputePipeline,
    /// Align on the GPU; otherwise [`Backend::align`] runs the CPU's. Set by [`crate::select`].
    pub(crate) align_on_gpu: bool,
}

/// What the alignment kernels are built for (align.wgsl): 16 × 16 tiles at every level, search
/// radii up to `PAD` (4) at the coarsest level and 2 at the finer ones (the finest level's
/// window also holds the ±2 px refinement), at least two levels.
const ALIGN_TILE: usize = 16;
const MAX_COARSE_RADIUS: i32 = 4;
const MAX_FINE_RADIUS: i32 = 2;
/// The median kernel's histogram holds whole-pixel offsets within ±128.
const MEDIAN_RANGE: i32 = 127;

#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct UnpackParams {
    w: u32,
    h: u32,
    white: f32,
    _pad: u32,
    black: [f32; 4],
}

#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct DownParams {
    sw: u32,
    sh: u32,
    dw: u32,
    dh: u32,
}

#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct LevelParams {
    w: u32,
    h: u32,
    tiles_x: u32,
    tiles_y: u32,
    prev_tiles_x: u32,
    prev_tiles_y: u32,
    has_prev: u32,
    radius: i32,
    refine: u32,
    prev_n: u32,
    _pad: [u32; 2],
}

/// Plane sizes of a pyramid, finest first (calotype_align's downsample: halved, at least 1).
fn level_sizes(width: usize, height: usize, levels: usize) -> Vec<(usize, usize)> {
    let mut v = vec![(width, height)];
    for _ in 1..levels {
        let (w, h) = *v.last().expect("level 0");
        v.push(((w / 2).max(1), (h / 2).max(1)));
    }
    v
}

/// Whether the kernels cover these parameters, and the coarse offsets stay within the median's
/// histogram: a level's offsets are at most twice the coarser level's plus its search radius.
fn gpu_align_supports(p: &AlignParams) -> bool {
    let levels = p.levels.max(1);
    let mut bound = p.coarse_radius;
    // Up to level 1, the finest level whose median is taken.
    for _ in 2..levels {
        bound = 2 * bound + p.fine_radius;
    }
    p.tile == ALIGN_TILE
        && p.coarse_tile == ALIGN_TILE
        && levels >= 2
        && (0..=MAX_COARSE_RADIUS).contains(&p.coarse_radius)
        && (0..=MAX_FINE_RADIUS).contains(&p.fine_radius)
        && bound <= MEDIAN_RANGE
}

#[repr(C)]
#[derive(Clone, Copy, bytemuck::Pod, bytemuck::Zeroable)]
struct Params {
    w: u32,
    h: u32,
    tile: u32,
    tiles_x: u32,
    tiles_y: u32,
    _pad: [u32; 3],
    noise_s: f32,
    noise_o: f32,
    full_below: f32,
    zero_above: f32,
    /// The frame's black level per CFA site and white level (warp normalises RAW16).
    black: [f32; 4],
    white: f32,
    _pad2: [u32; 3],
}

/// Quads back to a mosaic, one quad row (two mosaic rows) per task: `q` is mapped GPU memory,
/// uncached, so the reads are split across cores.
fn unquads(q: &[[f32; 4]], w: usize, h: usize) -> BayerPlane<f32> {
    let mut m = Plane::new(w * 2, h * 2, 0.0);
    m.data
        .par_chunks_mut(4 * w)
        .zip(q.par_chunks(w))
        .for_each(|(rows, quads)| {
            let (top, bottom) = rows.split_at_mut(2 * w);
            for ((t, b), &[p0, p1, p2, p3]) in top
                .as_chunks_mut::<2>()
                .0
                .iter_mut()
                .zip(bottom.as_chunks_mut::<2>().0)
                .zip(quads)
            {
                *t = [p0, p1];
                *b = [p2, p3];
            }
        });
    m
}

impl WgpuBackend {
    /// Opens a Vulkan adapter, or a GLES one when Vulkan has none (ADR-0004), and compiles
    /// the kernels.
    pub fn new() -> Result<Self, String> {
        let mut errors = Vec::new();
        for backends in [wgpu::Backends::VULKAN, wgpu::Backends::GL] {
            match Self::open(backends) {
                Ok(b) => return Ok(b),
                Err(e) => errors.push(format!("{backends:?}: {e}")),
            }
        }
        Err(errors.join("; "))
    }

    fn open(backends: wgpu::Backends) -> Result<Self, String> {
        let mut desc = wgpu::InstanceDescriptor::new_without_display_handle();
        desc.backends = backends;
        let instance = wgpu::Instance::new(desc);
        let adapter = pollster::block_on(instance.request_adapter(&wgpu::RequestAdapterOptions {
            power_preference: wgpu::PowerPreference::HighPerformance,
            ..Default::default()
        }))
        .map_err(|e| format!("no adapter: {e}"))?;
        let info = adapter.get_info();
        if !adapter
            .get_downlevel_capabilities()
            .flags
            .contains(wgpu::DownlevelFlags::COMPUTE_SHADERS)
        {
            return Err(format!("{} has no compute shaders", info.name));
        }
        // Shared CPU/GPU memory: RAW16 frames are written straight into storage buffers.
        let direct_features = if info.device_type == wgpu::DeviceType::IntegratedGpu {
            adapter.features() & wgpu::Features::MAPPABLE_PRIMARY_BUFFERS
        } else {
            wgpu::Features::empty()
        };
        let (device, queue) = pollster::block_on(adapter.request_device(&wgpu::DeviceDescriptor {
            label: Some("calotype-gpu"),
            required_features: direct_features,
            required_limits: adapter.limits(),
            default_queue: wgpu::QueueDescriptor { label: None },
            experimental_features: wgpu::ExperimentalFeatures::disabled(),
            memory_hints: wgpu::MemoryHints::MemoryUsage,
            trace: wgpu::Trace::Off,
        }))
        .map_err(|e| format!("{}: device request failed: {e}", info.name))?;
        let module = device.create_shader_module(wgpu::include_wgsl!("merge.wgsl"));
        // One explicit layout shared by all entry points, so one bind group serves them all.
        let entry = |binding: u32, ty: wgpu::BufferBindingType| wgpu::BindGroupLayoutEntry {
            binding,
            visibility: wgpu::ShaderStages::COMPUTE,
            ty: wgpu::BindingType::Buffer {
                ty,
                has_dynamic_offset: false,
                min_binding_size: None,
            },
            count: None,
        };
        let ro = wgpu::BufferBindingType::Storage { read_only: true };
        let rw = wgpu::BufferBindingType::Storage { read_only: false };
        let layout = device.create_bind_group_layout(&wgpu::BindGroupLayoutDescriptor {
            label: Some("merge"),
            entries: &[
                entry(0, wgpu::BufferBindingType::Uniform),
                entry(1, ro),
                entry(2, ro),
                entry(3, ro),
                entry(4, rw),
                entry(5, rw),
                entry(6, rw),
                entry(7, rw),
                entry(8, rw),
            ],
        });
        let pl = device.create_pipeline_layout(&wgpu::PipelineLayoutDescriptor {
            label: Some("merge"),
            bind_group_layouts: &[Some(&layout)],
            immediate_size: 0,
        });
        let pipe = |entry: &str| {
            device.create_compute_pipeline(&wgpu::ComputePipelineDescriptor {
                label: Some(entry),
                layout: Some(&pl),
                module: &module,
                entry_point: Some(entry),
                compilation_options: wgpu::PipelineCompilationOptions::default(),
                cache: None,
            })
        };
        let (warp, accumulate, normalize) = (pipe("warp"), pipe("accumulate"), pipe("normalize"));
        let prepare = pipe("prepare");
        let align_module = device.create_shader_module(wgpu::include_wgsl!("align.wgsl"));
        // Each alignment entry point gets the layout of the bindings it uses.
        let auto = |entry: &str| {
            device.create_compute_pipeline(&wgpu::ComputePipelineDescriptor {
                label: Some(entry),
                layout: None,
                module: &align_module,
                entry_point: Some(entry),
                compilation_options: wgpu::PipelineCompilationOptions::default(),
                cache: None,
            })
        };
        let (down, level, median) = (auto("down"), auto("level"), auto("median"));
        let unpack_module = device.create_shader_module(wgpu::include_wgsl!("unpack.wgsl"));
        let unpack = device.create_compute_pipeline(&wgpu::ComputePipelineDescriptor {
            label: Some("unpack"),
            layout: None,
            module: &unpack_module,
            entry_point: Some("unpack"),
            compilation_options: wgpu::PipelineCompilationOptions::default(),
            cache: None,
        });
        Ok(Self {
            device,
            queue,
            info,
            layout,
            warp,
            accumulate,
            normalize,
            prepare,
            unpack,
            direct_upload: !direct_features.is_empty(),
            down,
            level,
            median,
            align_on_gpu: true,
        })
    }

    pub fn adapter_name(&self) -> &str {
        &self.info.name
    }

    /// Runs the merge on a fixed small burst on both backends. Ok(max relative error) when
    /// the GPU matches; Err((error if measured, reason)) otherwise.
    pub fn self_test(&self) -> Result<f32, (Option<f32>, String)> {
        let b = self_test_burst();
        let cpu = CpuBackend.merge(
            &b.frames.iter().collect::<Vec<_>>(),
            0,
            &b.offsets,
            &b.sharp,
            &b.params,
        );
        let gpu = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            self.merge(
                &b.frames.iter().collect::<Vec<_>>(),
                0,
                &b.offsets,
                &b.sharp,
                &b.params,
            )
        }))
        .map_err(|_| (None, "GPU merge panicked".to_string()))?;
        let err = max_rel_error(&gpu.data.data, &cpu.data.data);
        if !(err.is_finite() && err < MAX_REL_ERROR) {
            return Err((
                Some(err),
                format!("self-test failed: max rel. error {err:.2e}"),
            ));
        }
        Ok(err)
    }

    /// Aligns the self-test burst on the GPU. Ok(largest offset difference from the CPU, px)
    /// within [`MAX_ALIGN_DIFF_PX`]; Err((difference if measured, reason)) otherwise.
    pub fn align_self_test(&self) -> Result<f32, (Option<f32>, String)> {
        let b = self_test_burst();
        let lumas: Vec<_> = b.frames.iter().map(RawFrame::luma_half).collect();
        let params = AlignParams::default();
        if !gpu_align_supports(&params) {
            return Err((None, "alignment parameters not supported on the GPU".into()));
        }
        let gpu = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            self.align_gpu(&lumas, 0, &params)
        }))
        .map_err(|_| (None, "GPU alignment panicked".to_string()))?;
        let px = max_offset_diff(&gpu.offsets, &b.offsets);
        if !(px.is_finite() && px <= MAX_ALIGN_DIFF_PX) {
            return Err((Some(px), format!("alignment self-test failed: {px:.2e} px")));
        }
        Ok(px)
    }

    fn uniform<T: bytemuck::Pod>(&self, value: &T) -> wgpu::Buffer {
        self.device
            .create_buffer_init(&wgpu::util::BufferInitDescriptor {
                label: Some("params"),
                contents: bytemuck::bytes_of(value),
                usage: wgpu::BufferUsages::UNIFORM,
            })
    }

    fn scratch(&self, label: &str, bytes: usize, extra: wgpu::BufferUsages) -> wgpu::Buffer {
        self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some(label),
            size: bytes.max(4) as u64,
            usage: wgpu::BufferUsages::STORAGE | extra,
            mapped_at_creation: false,
        })
    }

    fn bind(
        &self,
        pipeline: &wgpu::ComputePipeline,
        buffers: &[(u32, &wgpu::Buffer)],
    ) -> wgpu::BindGroup {
        let entries: Vec<_> = buffers
            .iter()
            .map(|(binding, b)| wgpu::BindGroupEntry {
                binding: *binding,
                resource: b.as_entire_binding(),
            })
            .collect();
        self.device.create_bind_group(&wgpu::BindGroupDescriptor {
            label: None,
            layout: &pipeline.get_bind_group_layout(0),
            entries: &entries,
        })
    }

    fn storage(&self, label: &str, contents: &[u8], extra: wgpu::BufferUsages) -> wgpu::Buffer {
        self.device
            .create_buffer_init(&wgpu::util::BufferInitDescriptor {
                label: Some(label),
                contents,
                usage: wgpu::BufferUsages::STORAGE | extra,
            })
    }

    /// A storage buffer holding `src`. On shared memory it is written in place, split across
    /// cores (uncached GPU-visible memory: one core writes ~400 MB/s).
    fn upload(&self, label: &str, src: &[u8]) -> wgpu::Buffer {
        if !self.direct_upload {
            return self.storage(label, src, wgpu::BufferUsages::empty());
        }
        let buf = self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some(label),
            size: src.len().max(4) as u64,
            usage: wgpu::BufferUsages::STORAGE | wgpu::BufferUsages::MAP_WRITE,
            mapped_at_creation: true,
        });
        const CHUNK: usize = 1 << 20;
        src.par_chunks(CHUNK).enumerate().for_each(|(k, s)| {
            let at = (k * CHUNK) as u64;
            buf.slice(at..at + s.len() as u64)
                .get_mapped_range_mut()
                .expect("mapped")
                .copy_from_slice(s);
        });
        buf.unmap();
        buf
    }

    fn run(&self, pipeline: &wgpu::ComputePipeline, bind: &wgpu::BindGroup, groups: (u32, u32)) {
        let mut enc = self
            .device
            .create_command_encoder(&wgpu::CommandEncoderDescriptor { label: None });
        {
            let mut pass = enc.begin_compute_pass(&wgpu::ComputePassDescriptor {
                label: None,
                timestamp_writes: None,
            });
            pass.set_pipeline(pipeline);
            pass.set_bind_group(0, bind, &[]);
            pass.dispatch_workgroups(groups.0, groups.1, 1);
        }
        self.queue.submit([enc.finish()]);
    }

    /// Encodes the pyramid above `base` (the plane at `sizes[0]`) into `levels[1..]`.
    fn encode_pyramid(
        &self,
        pass: &mut wgpu::ComputePass,
        base: &wgpu::Buffer,
        levels: &[wgpu::Buffer],
        sizes: &[(usize, usize)],
        down: &[wgpu::Buffer],
    ) {
        pass.set_pipeline(&self.down);
        for l in 1..sizes.len() {
            let src = if l == 1 { base } else { &levels[l - 1] };
            let bg = self.bind(&self.down, &[(12, &down[l - 1]), (6, src), (7, &levels[l])]);
            pass.set_bind_group(0, &bg, &[]);
            let (dw, dh) = sizes[l];
            pass.dispatch_workgroups((dw as u32).div_ceil(16), (dh as u32).div_ceil(16), 1);
        }
    }

    /// calotype_align::align_burst on the GPU. Per frame: upload its luma, build its pyramid and
    /// align it coarse to fine, in one submission; the offsets of every frame are read back once
    /// at the end. At most two frames are in flight, so at most two lumas are uploaded at once.
    fn align_gpu(&self, lumas: &[Plane<f32>], reference: usize, params: &AlignParams) -> AlignRun {
        let t0 = Instant::now();
        let r = &lumas[reference];
        let sizes = level_sizes(r.width, r.height, params.levels.max(1));
        let levels = sizes.len();
        let tiles = |(w, h): (usize, usize)| (w.div_ceil(ALIGN_TILE), h.div_ceil(ALIGN_TILE));
        let none = wgpu::BufferUsages::empty();
        let down: Vec<_> = (1..levels)
            .map(|l| {
                self.uniform(&DownParams {
                    sw: sizes[l - 1].0 as u32,
                    sh: sizes[l - 1].1 as u32,
                    dw: sizes[l].0 as u32,
                    dh: sizes[l].1 as u32,
                })
            })
            .collect();
        let level_params: Vec<_> = (0..levels)
            .map(|l| {
                let (tx, ty) = tiles(sizes[l]);
                let coarsest = l + 1 == levels;
                let (px, py) = if coarsest {
                    (1, 1)
                } else {
                    tiles(sizes[l + 1])
                };
                self.uniform(&LevelParams {
                    w: sizes[l].0 as u32,
                    h: sizes[l].1 as u32,
                    tiles_x: tx as u32,
                    tiles_y: ty as u32,
                    prev_tiles_x: px as u32,
                    prev_tiles_y: py as u32,
                    has_prev: u32::from(!coarsest),
                    radius: if coarsest {
                        params.coarse_radius
                    } else {
                        params.fine_radius
                    },
                    refine: u32::from(l == 0),
                    prev_n: if coarsest { 0 } else { (px * py) as u32 },
                    _pad: [0; 2],
                })
            })
            .collect();
        // Level 0 of each pyramid is the uploaded luma itself: `*_pyr[0]` stays unused.
        let pyramid = |label| -> Vec<_> {
            sizes
                .iter()
                .enumerate()
                .map(|(l, &(w, h))| self.scratch(label, if l == 0 { 4 } else { w * h * 4 }, none))
                .collect()
        };
        let (ref_pyr, frame_pyr) = (pyramid("ref pyramid"), pyramid("frame pyramid"));
        let offs: Vec<_> = sizes
            .iter()
            .map(|&s| {
                let (tx, ty) = tiles(s);
                self.scratch("offsets", tx * ty * 8, wgpu::BufferUsages::COPY_SRC)
            })
            .collect();
        let meds: Vec<_> = sizes
            .iter()
            .map(|_| self.scratch("median", 8, none))
            .collect();
        let n0 = {
            let (tx, ty) = tiles(sizes[0]);
            tx * ty
        };
        let others: Vec<usize> = (0..lumas.len()).filter(|&i| i != reference).collect();
        let result = self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("all offsets"),
            size: (others.len().max(1) * n0 * 8) as u64,
            usage: wgpu::BufferUsages::COPY_DST | wgpu::BufferUsages::MAP_READ,
            mapped_at_creation: false,
        });

        let mut upload_ms = 0.0;
        let mut wait_ms = 0.0;
        let mut submit_ms = 0.0;
        let ms = |t: Instant| t.elapsed().as_secs_f64() * 1e3;
        let t = Instant::now();
        let ref_base = self.upload("ref luma", bytemuck::cast_slice(&r.data));
        upload_ms += ms(t);
        let mut submitted: Vec<Option<wgpu::SubmissionIndex>> = Vec::new();
        for (k, &i) in others.iter().enumerate() {
            let f = &lumas[i];
            assert_eq!((r.width, r.height), (f.width, f.height), "size mismatch");
            if k >= 2 {
                let t = Instant::now();
                self.device
                    .poll(wgpu::PollType::Wait {
                        submission_index: submitted[k - 2].clone(),
                        timeout: None,
                    })
                    .expect("GPU poll failed");
                wait_ms += ms(t);
            }
            let t = Instant::now();
            let base = self.upload("frame luma", bytemuck::cast_slice(&f.data));
            upload_ms += ms(t);
            let te = Instant::now();
            let mut enc = self
                .device
                .create_command_encoder(&wgpu::CommandEncoderDescriptor {
                    label: Some("align"),
                });
            {
                let mut pass = enc.begin_compute_pass(&wgpu::ComputePassDescriptor {
                    label: Some("align"),
                    timestamp_writes: None,
                });
                if k == 0 {
                    self.encode_pyramid(&mut pass, &ref_base, &ref_pyr, &sizes, &down);
                }
                self.encode_pyramid(&mut pass, &base, &frame_pyr, &sizes, &down);
                for l in (0..levels).rev() {
                    let coarsest = l + 1 == levels;
                    // The coarsest level has no coarser one: any buffer stands in.
                    let prev = if coarsest { &offs[l] } else { &offs[l + 1] };
                    if !coarsest {
                        let bg = self.bind(
                            &self.median,
                            &[(0, &level_params[l]), (3, prev), (10, &meds[l])],
                        );
                        pass.set_pipeline(&self.median);
                        pass.set_bind_group(0, &bg, &[]);
                        pass.dispatch_workgroups(1, 1, 1);
                    }
                    let (rb, fb) = if l == 0 {
                        (&ref_base, &base)
                    } else {
                        (&ref_pyr[l], &frame_pyr[l])
                    };
                    let prev = if coarsest { &meds[l] } else { prev };
                    let bg = self.bind(
                        &self.level,
                        &[
                            (0, &level_params[l]),
                            (1, rb),
                            (2, fb),
                            (3, prev),
                            (4, &offs[l]),
                            (5, &meds[l]),
                        ],
                    );
                    let (tx, ty) = tiles(sizes[l]);
                    pass.set_pipeline(&self.level);
                    pass.set_bind_group(0, &bg, &[]);
                    pass.dispatch_workgroups(tx as u32, ty as u32, 1);
                }
            }
            enc.copy_buffer_to_buffer(&offs[0], 0, &result, (k * n0 * 8) as u64, (n0 * 8) as u64);
            submitted.push(self.queue.submit([enc.finish()]));
            // Some drivers (Mesa on the desktop) run the work inside submit.
            submit_ms += ms(te);
        }
        let t = Instant::now();
        result.slice(..).map_async(wgpu::MapMode::Read, |_| {});
        self.device
            .poll(wgpu::PollType::wait_indefinitely())
            .expect("GPU poll failed");
        wait_ms += ms(t);
        let all: Vec<[f32; 2]> =
            bytemuck::cast_slice(&result.slice(..).get_mapped_range().expect("mapped")).to_vec();
        let (tx, ty) = tiles(sizes[0]);
        let mut sets = all.chunks(n0);
        let offsets = (0..lumas.len())
            .map(|i| {
                if i == reference {
                    TileOffsets::zero(r.width, r.height, ALIGN_TILE)
                } else {
                    TileOffsets {
                        tile: ALIGN_TILE,
                        tiles_x: tx,
                        tiles_y: ty,
                        offsets: sets.next().expect("one set per frame").to_vec(),
                    }
                }
            })
            .collect();
        AlignRun {
            offsets,
            backend: self.name(),
            timings_ms: vec![
                ("upload", upload_ms),
                ("encode_submit", submit_ms),
                ("gpu_wait", wait_ms),
                ("total", ms(t0)),
            ],
        }
    }
}

impl Backend for WgpuBackend {
    fn name(&self) -> String {
        format!("wgpu/{:?}/{}", self.info.backend, self.info.name)
    }

    fn align(&self, lumas: &[Plane<f32>], reference: usize, params: &AlignParams) -> AlignRun {
        // Parameters the kernels are not built for stay on the CPU, as does a single frame.
        if !self.align_on_gpu || !gpu_align_supports(params) || lumas.len() < 2 {
            return CpuBackend.align(lumas, reference, params);
        }
        self.align_gpu(lumas, reference, params)
    }

    fn aligns_on_cpu(&self, params: &AlignParams, frames: usize) -> bool {
        !self.align_on_gpu || !gpu_align_supports(params) || frames < 2
    }

    fn merge(
        &self,
        frames: &[&RawFrame],
        reference: usize,
        offsets: &[TileOffsets],
        sharp: &[Vec<f32>],
        params: &MergeParams,
    ) -> MergedRaw {
        assert_eq!(
            sharp.len(),
            offsets.len(),
            "one set of sharpness weights per frame"
        );
        self.merge_streamed(
            frames,
            reference,
            &mut |i| (offsets[i].clone(), sharp[i].clone()),
            params,
        )
    }

    fn merge_streamed(
        &self,
        frames: &[&RawFrame],
        reference: usize,
        next: &mut dyn FnMut(usize) -> (TileOffsets, Vec<f32>),
        params: &MergeParams,
    ) -> MergedRaw {
        // Per tile: offset and sharpness weight, as one vec4 (merge.wgsl `offsets`).
        let tiles = |o: &TileOffsets, sharp: &[f32]| -> Vec<[f32; 4]> {
            assert_eq!(
                sharp.len(),
                o.offsets.len(),
                "one sharpness weight per tile"
            );
            o.offsets
                .iter()
                .zip(sharp)
                .map(|(&[dx, dy], &s)| [dx, dy, s, 0.0])
                .collect()
        };
        let (w, h) = (
            frames[reference].data.width / 2,
            frames[reference].data.height / 2,
        );
        let n = w * h;

        // RAW16 goes up as is (half the bytes of float quads); warp normalises it on the GPU.
        let upload = |f: &RawFrame| -> wgpu::Buffer {
            assert_eq!(
                (f.data.width, f.data.height),
                (2 * w, 2 * h),
                "size mismatch"
            );
            self.upload("raw16", bytemuck::cast_slice(&f.data.data))
        };
        let ref_buf = self.scratch("ref", n * 16, wgpu::BufferUsages::empty());
        {
            let f = &frames[reference];
            let raw = upload(f);
            let u = self.uniform(&UnpackParams {
                w: w as u32,
                h: h as u32,
                white: f.white,
                _pad: 0,
                black: f.black,
            });
            let bg = self.bind(&self.unpack, &[(0, &u), (1, &raw), (2, &ref_buf)]);
            self.run(
                &self.unpack,
                &bg,
                ((w as u32).div_ceil(8), (h as u32).div_ceil(8)),
            );
        }
        // On shared memory the results are mapped in place; otherwise copied out.
        let out = if self.direct_upload {
            wgpu::BufferUsages::MAP_READ
        } else {
            wgpu::BufferUsages::COPY_SRC
        };
        let acc = self.scratch("acc", n * 16, out);
        let wsum = self.scratch("wsum", n * 4, out);
        let warped = self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("warped"),
            size: (n * 16) as u64,
            usage: wgpu::BufferUsages::STORAGE,
            mapped_at_creation: false,
        });
        let ref_l = self.scratch("ref luma", n * 4, wgpu::BufferUsages::empty());
        let warped_l = self.scratch("warped luma", n * 4, wgpu::BufferUsages::empty());
        let groups = ((w as u32).div_ceil(8), (h as u32).div_ceil(8));

        let params_buf = |o: &TileOffsets, f: &RawFrame| {
            let p = Params {
                w: w as u32,
                h: h as u32,
                tile: o.tile as u32,
                tiles_x: o.tiles_x as u32,
                tiles_y: o.tiles_y as u32,
                _pad: [0; 3],
                noise_s: params.noise[0],
                noise_o: params.noise[1],
                full_below: params.full_weight_below,
                zero_above: params.zero_weight_above,
                black: f.black,
                white: f.white,
                _pad2: [0; 3],
            };
            self.device
                .create_buffer_init(&wgpu::util::BufferInitDescriptor {
                    label: Some("params"),
                    contents: bytemuck::bytes_of(&p),
                    usage: wgpu::BufferUsages::UNIFORM,
                })
        };
        let bind = |ubuf: &wgpu::Buffer, frame: &wgpu::Buffer, offs: &wgpu::Buffer| {
            let buffers = [
                ubuf, &ref_buf, frame, offs, &warped, &acc, &wsum, &ref_l, &warped_l,
            ];
            let entries: Vec<_> = buffers
                .iter()
                .enumerate()
                .map(|(i, b)| wgpu::BindGroupEntry {
                    binding: i as u32,
                    resource: b.as_entire_binding(),
                })
                .collect();
            self.device.create_bind_group(&wgpu::BindGroupDescriptor {
                label: None,
                layout: &self.layout,
                entries: &entries,
            })
        };

        // The prepare and normalise passes use only params, ref, acc, wsum and ref_l; the
        // other slots get stand-ins.
        let (ref_offsets, ref_sharp) = next(reference);
        let ubuf = params_buf(&ref_offsets, frames[reference]);
        let ob = self.storage(
            "offsets",
            bytemuck::cast_slice(&tiles(&ref_offsets, &ref_sharp)),
            wgpu::BufferUsages::empty(),
        );
        let bg_ref = bind(&ubuf, &ref_buf, &ob);
        self.run(&self.prepare, &bg_ref, ((n as u32).div_ceil(64), 1));

        // Submitted without waiting: the GPU merges frame i while `next` aligns frame i + 1.
        for i in (0..frames.len()).filter(|&i| i != reference) {
            let (o, sharp) = next(i);
            let ubuf = params_buf(&o, frames[i]);
            let raw = upload(frames[i]);
            let ob = self.storage(
                "offsets",
                bytemuck::cast_slice(&tiles(&o, &sharp)),
                wgpu::BufferUsages::empty(),
            );
            let bg = bind(&ubuf, &raw, &ob);
            let mut enc = self
                .device
                .create_command_encoder(&wgpu::CommandEncoderDescriptor { label: None });
            {
                let mut pass = enc.begin_compute_pass(&wgpu::ComputePassDescriptor {
                    label: None,
                    timestamp_writes: None,
                });
                pass.set_bind_group(0, &bg, &[]);
                pass.set_pipeline(&self.warp);
                pass.dispatch_workgroups(groups.0, groups.1, 1);
                pass.set_pipeline(&self.accumulate);
                pass.dispatch_workgroups(groups.0, groups.1, 1);
            }
            self.queue.submit([enc.finish()]);
        }
        let mut enc = self
            .device
            .create_command_encoder(&wgpu::CommandEncoderDescriptor { label: None });
        {
            let mut pass = enc.begin_compute_pass(&wgpu::ComputePassDescriptor {
                label: None,
                timestamp_writes: None,
            });
            pass.set_pipeline(&self.normalize);
            pass.set_bind_group(0, &bg_ref, &[]);
            pass.dispatch_workgroups((n as u32).div_ceil(64), 1, 1);
        }
        let (read_acc, read_w) = if self.direct_upload {
            (acc, wsum)
        } else {
            let read = |label, bytes: usize| {
                self.device.create_buffer(&wgpu::BufferDescriptor {
                    label: Some(label),
                    size: bytes as u64,
                    usage: wgpu::BufferUsages::COPY_DST | wgpu::BufferUsages::MAP_READ,
                    mapped_at_creation: false,
                })
            };
            let (ra, rw) = (read("read acc", n * 16), read("read wsum", n * 4));
            enc.copy_buffer_to_buffer(&acc, 0, &ra, 0, (n * 16) as u64);
            enc.copy_buffer_to_buffer(&wsum, 0, &rw, 0, (n * 4) as u64);
            (ra, rw)
        };
        self.queue.submit([enc.finish()]);

        read_acc.slice(..).map_async(wgpu::MapMode::Read, |_| {});
        read_w.slice(..).map_async(wgpu::MapMode::Read, |_| {});
        self.device
            .poll(wgpu::PollType::wait_indefinitely())
            .expect("GPU poll failed");
        let data = unquads(
            bytemuck::cast_slice(&read_acc.slice(..).get_mapped_range().expect("mapped")),
            w,
            h,
        );
        let wsum_host = read_w.slice(..).get_mapped_range().expect("mapped");
        let effective = bytemuck::cast_slice::<u8, f32>(&wsum_host)
            .par_iter()
            .map(|&v| v as f64)
            .sum::<f64>()
            / n.max(1) as f64;
        MergedRaw {
            data,
            effective_frames: effective as f32,
        }
    }
}
