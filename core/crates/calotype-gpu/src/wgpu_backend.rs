// SPDX-License-Identifier: Apache-2.0
//! wgpu (Vulkan, then GLES) implementation of [`Backend`].

use calotype_align::{AlignParams, TileOffsets};
use calotype_image::{BayerPlane, Plane};
use calotype_merge::{MergeParams, MergedRaw};
use std::borrow::Cow;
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
}

/// Packs the four CFA sites of each Bayer quad into one `[f32; 4]`.
fn quads(m: &BayerPlane<f32>) -> Vec<[f32; 4]> {
    let (w, h) = (m.width / 2, m.height / 2);
    let mut v = Vec::with_capacity(w * h);
    for y in 0..h {
        for x in 0..w {
            v.push([
                m.get(2 * x, 2 * y),
                m.get(2 * x + 1, 2 * y),
                m.get(2 * x, 2 * y + 1),
                m.get(2 * x + 1, 2 * y + 1),
            ]);
        }
    }
    v
}

fn unquads(q: &[[f32; 4]], w: usize, h: usize) -> BayerPlane<f32> {
    let mut m = Plane::new(w * 2, h * 2, 0.0);
    for y in 0..h {
        for x in 0..w {
            let [a, b, c, d] = q[y * w + x];
            m.set(2 * x, 2 * y, a);
            m.set(2 * x + 1, 2 * y, b);
            m.set(2 * x, 2 * y + 1, c);
            m.set(2 * x + 1, 2 * y + 1, d);
        }
    }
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
        let (device, queue) = pollster::block_on(adapter.request_device(&wgpu::DeviceDescriptor {
            label: Some("calotype-gpu"),
            required_features: wgpu::Features::empty(),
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
        let (burst, offsets, params) = self_test_burst();
        let frame = |i: usize| Cow::Borrowed(&burst[i]);
        let cpu = CpuBackend.merge(&frame, 0, &offsets, &params);
        let gpu = std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            self.merge(&frame, 0, &offsets, &params)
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

    fn merge<'a>(
        &self,
        frame: &dyn Fn(usize) -> Cow<'a, BayerPlane<f32>>,
        reference: usize,
        offsets: &[TileOffsets],
        params: &MergeParams,
    ) -> MergedRaw {
        let reference_frame = frame(reference);
        let (w, h) = (reference_frame.width / 2, reference_frame.height / 2);
        let n = w * h;
        let ref_q = quads(&reference_frame);
        drop(reference_frame);
        let copy = wgpu::BufferUsages::COPY_SRC | wgpu::BufferUsages::COPY_DST;

        let ref_buf = self.storage(
            "ref",
            bytemuck::cast_slice(&ref_q),
            wgpu::BufferUsages::empty(),
        );
        let acc = self.storage("acc", bytemuck::cast_slice(&ref_q), copy);
        let wsum = self.storage("wsum", bytemuck::cast_slice(&vec![1.0f32; n]), copy);
        let warped = self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("warped"),
            size: (n * 16) as u64,
            usage: wgpu::BufferUsages::STORAGE,
            mapped_at_creation: false,
        });
        let groups = ((w as u32).div_ceil(8), (h as u32).div_ceil(8));

        let params_buf = |o: &TileOffsets| {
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
            };
            self.device
                .create_buffer_init(&wgpu::util::BufferInitDescriptor {
                    label: Some("params"),
                    contents: bytemuck::bytes_of(&p),
                    usage: wgpu::BufferUsages::UNIFORM,
                })
        };
        let bind = |ubuf: &wgpu::Buffer, frame: &wgpu::Buffer, offs: &wgpu::Buffer| {
            let buffers = [ubuf, &ref_buf, frame, offs, &warped, &acc, &wsum];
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

        for (i, o) in offsets.iter().enumerate() {
            if i == reference {
                continue;
            }
            let ubuf = params_buf(o);
            // Separate statement: the normalised frame is freed before the upload buffer exists.
            let q = quads(&frame(i));
            let fq = self.storage(
                "frame",
                bytemuck::cast_slice(&q),
                wgpu::BufferUsages::empty(),
            );
            drop(q);
            let ob = self.storage(
                "offsets",
                bytemuck::cast_slice(&o.offsets),
                wgpu::BufferUsages::empty(),
            );
            let bg = bind(&ubuf, &fq, &ob);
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

        // The normalise pass reads only params, acc and wsum; the other slots get stand-ins.
        let ubuf = params_buf(&offsets[reference]);
        let ob = self.storage(
            "offsets",
            bytemuck::cast_slice(&offsets[reference].offsets),
            wgpu::BufferUsages::empty(),
        );
        let bg_norm = bind(&ubuf, &ref_buf, &ob);

        let read_acc = self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("read acc"),
            size: (n * 16) as u64,
            usage: wgpu::BufferUsages::COPY_DST | wgpu::BufferUsages::MAP_READ,
            mapped_at_creation: false,
        });
        let read_w = self.device.create_buffer(&wgpu::BufferDescriptor {
            label: Some("read wsum"),
            size: (n * 4) as u64,
            usage: wgpu::BufferUsages::COPY_DST | wgpu::BufferUsages::MAP_READ,
            mapped_at_creation: false,
        });
        let mut enc = self
            .device
            .create_command_encoder(&wgpu::CommandEncoderDescriptor { label: None });
        {
            let mut pass = enc.begin_compute_pass(&wgpu::ComputePassDescriptor {
                label: None,
                timestamp_writes: None,
            });
            pass.set_pipeline(&self.normalize);
            pass.set_bind_group(0, &bg_norm, &[]);
            pass.dispatch_workgroups((n as u32).div_ceil(64), 1, 1);
        }
        enc.copy_buffer_to_buffer(&acc, 0, &read_acc, 0, (n * 16) as u64);
        enc.copy_buffer_to_buffer(&wsum, 0, &read_w, 0, (n * 4) as u64);
        self.queue.submit([enc.finish()]);

        read_acc.slice(..).map_async(wgpu::MapMode::Read, |_| {});
        read_w.slice(..).map_async(wgpu::MapMode::Read, |_| {});
        self.device
            .poll(wgpu::PollType::wait_indefinitely())
            .expect("GPU poll failed");
        let merged: Vec<[f32; 4]> =
            bytemuck::cast_slice(&read_acc.slice(..).get_mapped_range().expect("mapped")).to_vec();
        let wsum_host: Vec<f32> =
            bytemuck::cast_slice(&read_w.slice(..).get_mapped_range().expect("mapped")).to_vec();
        let effective = wsum_host.iter().map(|&v| v as f64).sum::<f64>() / n.max(1) as f64;
        MergedRaw {
            data: unquads(&merged, w, h),
            effective_frames: effective as f32,
        }
    }
}
