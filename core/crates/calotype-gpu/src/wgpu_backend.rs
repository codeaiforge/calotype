// SPDX-License-Identifier: Apache-2.0
//! wgpu (Vulkan, then GLES) implementation of [`Backend`].

use calotype_align::{AlignParams, TileOffsets};
use calotype_image::{BayerPlane, Plane, RawFrame};
use calotype_merge::{MergeParams, MergedRaw};
use rayon::prelude::*;
use wgpu::util::DeviceExt;

use crate::{Backend, CpuBackend, MAX_REL_ERROR, max_rel_error, self_test_burst};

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
    down_h: wgpu::ComputePipeline,
    down_v: wgpu::ComputePipeline,
    guess_strips: wgpu::ComputePipeline,
    guess_pick: wgpu::ComputePipeline,
    search_strips: wgpu::ComputePipeline,
    search_pick: wgpu::ComputePipeline,
    refine: wgpu::ComputePipeline,
}

/// Tile size the alignment kernels are built for, the strips each tile is summed in, and
/// the guesses per tile (align.wgsl).
const ALIGN_TILE: usize = 16;
const STRIPS: usize = 4;
const GUESSES: usize = 10;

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
    tile: u32,
    tiles_x: u32,
    prev_tile: u32,
    prev_tiles_x: u32,
    prev_tiles_y: u32,
    has_prev: u32,
    radius: i32,
    refine: u32,
    med_x: i32,
    med_y: i32,
}

/// One pyramid level on the GPU.
struct GpuPlane {
    buf: wgpu::Buffer,
    width: usize,
    height: usize,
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
        let (down_h, down_v) = (auto("down_h"), auto("down_v"));
        let unpack_module = device.create_shader_module(wgpu::include_wgsl!("unpack.wgsl"));
        let unpack = device.create_compute_pipeline(&wgpu::ComputePipelineDescriptor {
            label: Some("unpack"),
            layout: None,
            module: &unpack_module,
            entry_point: Some("unpack"),
            compilation_options: wgpu::PipelineCompilationOptions::default(),
            cache: None,
        });
        let (guess_strips, guess_pick) = (auto("guess_strips"), auto("guess_pick"));
        let (search_strips, search_pick) = (auto("search_strips"), auto("search_pick"));
        let refine = auto("refine");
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
            down_h,
            down_v,
            guess_strips,
            guess_pick,
            search_strips,
            search_pick,
            refine,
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

    fn read_back<T: bytemuck::Pod>(&self, buf: &wgpu::Buffer, len: usize) -> Vec<T> {
        let bytes = (len * std::mem::size_of::<T>()) as u64;
        let read = self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("read back"),
            size: bytes,
            usage: wgpu::BufferUsages::COPY_DST | wgpu::BufferUsages::MAP_READ,
            mapped_at_creation: false,
        });
        let mut enc = self
            .device
            .create_command_encoder(&wgpu::CommandEncoderDescriptor { label: None });
        enc.copy_buffer_to_buffer(buf, 0, &read, 0, bytes);
        self.queue.submit([enc.finish()]);
        read.slice(..).map_async(wgpu::MapMode::Read, |_| {});
        self.device
            .poll(wgpu::PollType::wait_indefinitely())
            .expect("GPU poll failed");
        bytemuck::cast_slice(&read.slice(..).get_mapped_range().expect("mapped")).to_vec()
    }

    /// Gaussian pyramid of `p` (calotype_align's), built and kept on the GPU.
    fn pyramid(&self, p: &Plane<f32>, levels: usize) -> Vec<GpuPlane> {
        let mut v = vec![GpuPlane {
            buf: self.storage(
                "luma",
                bytemuck::cast_slice(&p.data),
                wgpu::BufferUsages::empty(),
            ),
            width: p.width,
            height: p.height,
        }];
        for _ in 1..levels {
            let s = v.last().expect("level 0");
            let (dw, dh) = ((s.width / 2).max(1), (s.height / 2).max(1));
            let u = self.uniform(&DownParams {
                sw: s.width as u32,
                sh: s.height as u32,
                dw: dw as u32,
                dh: dh as u32,
            });
            let tmp = self.scratch(
                "pyramid tmp",
                dw * s.height * 4,
                wgpu::BufferUsages::empty(),
            );
            let dst = self.scratch("pyramid level", dw * dh * 4, wgpu::BufferUsages::empty());
            let bh = self.bind(&self.down_h, &[(5, &u), (6, &s.buf), (7, &tmp)]);
            self.run(
                &self.down_h,
                &bh,
                ((dw as u32).div_ceil(8), (s.height as u32).div_ceil(8)),
            );
            let bv = self.bind(&self.down_v, &[(5, &u), (6, &tmp), (7, &dst)]);
            self.run(
                &self.down_v,
                &bv,
                ((dw as u32).div_ceil(8), (dh as u32).div_ceil(8)),
            );
            v.push(GpuPlane {
                buf: dst,
                width: dw,
                height: dh,
            });
        }
        v
    }

    /// calotype_align::align on GPU pyramids, coarse to fine. Each level's offsets are read
    /// back for the median candidate of the next level.
    fn align_pyramids(
        &self,
        rp: &[GpuPlane],
        fp: &[GpuPlane],
        params: &AlignParams,
    ) -> TileOffsets {
        let mut prev: Option<(TileOffsets, wgpu::Buffer)> = None;
        for lvl in (0..rp.len()).rev() {
            let (r, f) = (&rp[lvl], &fp[lvl]);
            let mut out = TileOffsets::zero(r.width, r.height, ALIGN_TILE);
            let (med, prev_dims) = match &prev {
                None => ((0, 0), (1, 1, 1)),
                Some((p, _)) => {
                    let med = |k: usize| {
                        let mut v: Vec<f32> = p.offsets.iter().map(|o| o[k]).collect();
                        let m = v.len() / 2;
                        (*v.select_nth_unstable_by(m, f32::total_cmp).1 * 2.0).round() as i32
                    };
                    ((med(0), med(1)), (p.tile, p.tiles_x, p.tiles_y))
                }
            };
            let radius = if prev.is_none() {
                params.coarse_radius
            } else {
                params.fine_radius
            };
            let u = self.uniform(&LevelParams {
                w: r.width as u32,
                h: r.height as u32,
                tile: ALIGN_TILE as u32,
                tiles_x: out.tiles_x as u32,
                prev_tile: prev_dims.0 as u32,
                prev_tiles_x: prev_dims.1 as u32,
                prev_tiles_y: prev_dims.2 as u32,
                has_prev: prev.is_some() as u32,
                radius,
                refine: (lvl == 0) as u32,
                med_x: med.0,
                med_y: med.1,
            });
            let n = out.offsets.len();
            let out_buf = self.scratch("offsets", n * 8, wgpu::BufferUsages::COPY_SRC);
            let none = self.scratch("no offsets", 8, wgpu::BufferUsages::empty());
            let prev_buf = prev.as_ref().map_or(&none, |(_, b)| b);
            // Zero-initialised: the coarsest level searches around (0, 0).
            let guess = self.scratch("guesses", n * 8, wgpu::BufferUsages::empty());
            let side = 2 * radius as usize + 1;
            let parts = self.scratch(
                "partial sums",
                n * STRIPS * 8 * (side * side).max(GUESSES),
                wgpu::BufferUsages::empty(),
            );
            let strips = (n * STRIPS).div_ceil(64) as u32;
            let tiles = n.div_ceil(64) as u32;
            if prev.is_some() {
                let b = (0, &u);
                let bg = self.bind(
                    &self.guess_strips,
                    &[b, (1, &r.buf), (2, &f.buf), (3, prev_buf), (8, &parts)],
                );
                self.run(&self.guess_strips, &bg, (strips, GUESSES as u32));
                let bg = self.bind(
                    &self.guess_pick,
                    &[b, (3, prev_buf), (8, &parts), (9, &guess)],
                );
                self.run(&self.guess_pick, &bg, (tiles, 1));
            }
            let bg = self.bind(
                &self.search_strips,
                &[(0, &u), (1, &r.buf), (2, &f.buf), (8, &parts), (9, &guess)],
            );
            self.run(&self.search_strips, &bg, (strips, (side * side) as u32));
            let bg = self.bind(
                &self.search_pick,
                &[(0, &u), (4, &out_buf), (8, &parts), (9, &guess)],
            );
            self.run(&self.search_pick, &bg, (tiles, 1));
            if lvl == 0 {
                let bg = self.bind(
                    &self.refine,
                    &[(0, &u), (1, &r.buf), (2, &f.buf), (4, &out_buf)],
                );
                self.run(&self.refine, &bg, (out.tiles_x as u32, out.tiles_y as u32));
            }
            out.offsets = self.read_back(&out_buf, n);
            prev = Some((out, out_buf));
        }
        prev.expect("at least one level").0
    }

    fn storage(&self, label: &str, contents: &[u8], extra: wgpu::BufferUsages) -> wgpu::Buffer {
        self.device
            .create_buffer_init(&wgpu::util::BufferInitDescriptor {
                label: Some(label),
                contents,
                usage: wgpu::BufferUsages::STORAGE | extra,
            })
    }
}

impl Backend for WgpuBackend {
    fn name(&self) -> String {
        format!("wgpu/{:?}/{}", self.info.backend, self.info.name)
    }

    fn align_burst(
        &self,
        lumas: &[Plane<f32>],
        reference: usize,
        params: &AlignParams,
    ) -> Vec<TileOffsets> {
        // The kernels are built for 16×16 tiles; other tile sizes stay on the CPU.
        if params.tile != ALIGN_TILE || params.coarse_tile != ALIGN_TILE {
            return CpuBackend.align_burst(lumas, reference, params);
        }
        let levels = params.levels.max(1);
        let ref_pyr = self.pyramid(&lumas[reference], levels);
        lumas
            .iter()
            .map(|l| {
                let frame_pyr = self.pyramid(l, levels);
                self.align_pyramids(&ref_pyr, &frame_pyr, params)
            })
            .collect()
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
        // Per tile: offset and sharpness weight, as one vec4 (merge.wgsl `offsets`).
        let tiles = |i: usize| -> Vec<[f32; 4]> {
            offsets[i]
                .offsets
                .iter()
                .zip(&sharp[i])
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
            let src: &[u8] = bytemuck::cast_slice(&f.data.data);
            if !self.direct_upload {
                return self.storage("raw16", src, wgpu::BufferUsages::empty());
            }
            let buf = self.device.create_buffer(&wgpu::BufferDescriptor {
                label: Some("raw16 mapped"),
                size: src.len() as u64,
                usage: wgpu::BufferUsages::STORAGE | wgpu::BufferUsages::MAP_WRITE,
                mapped_at_creation: true,
            });
            // Uncached GPU-visible memory: one core writes ~400 MB/s, so split the copy.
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
        let ubuf = params_buf(&offsets[reference], frames[reference]);
        let ob = self.storage(
            "offsets",
            bytemuck::cast_slice(&tiles(reference)),
            wgpu::BufferUsages::empty(),
        );
        let bg_ref = bind(&ubuf, &ref_buf, &ob);
        self.run(&self.prepare, &bg_ref, ((n as u32).div_ceil(64), 1));

        for (i, o) in offsets.iter().enumerate() {
            if i == reference {
                continue;
            }
            let ubuf = params_buf(o, frames[i]);
            let raw = upload(frames[i]);
            let ob = self.storage(
                "offsets",
                bytemuck::cast_slice(&tiles(i)),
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
