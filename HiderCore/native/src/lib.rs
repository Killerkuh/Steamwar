/*
 *   This file is a part of the SteamWar software.
 *
 *   Copyright (C) 2026 SteamWar.de-Serverteam
 *
 *   This program is free software: you can redistribute it and/or modify
 *   it under the terms of the GNU Affero General Public License as published by
 *   the Free Software Foundation, either version 3 of the License, or
 *   (at your option) any later version.
 *
 *   This program is distributed in the hope that it will be useful,
 *   but WITHOUT ANY WARRANTY; without even the implied warranty of
 *   MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 *   GNU Affero General Public License for more details.
 *
 *   You should have received a copy of the GNU Affero General Public License
 *   along with this program.  If not, see <https://www.gnu.org/licenses/>.
 */

//! JNI bindings for `de.steamwar.visibility.VoxelVisSolver` (SteamWar HiderCore).
//!
//! One opaque `long` handle owns one native `Solver` per region (non-overlapping calls per handle).
//! Cells use `voxelvis` layout: `(x * ys + y) * zs + z`, 1 face-mask byte per cell, `u64` visibility bitset.
//! Errors become Java exceptions; panics become `RuntimeException` rather than unwinding into the JVM.
//!
//! Build: `cargo build --release --manifest-path HiderCore/native/Cargo.toml`
//! Loaded via `-Dsteamwar.voxelvis.library=<path>` or `java.library.path`.

use jni::JNIEnv;
use jni::objects::{JByteArray, JClass, JIntArray, JLongArray};
use jni::sys::{jint, jintArray, jlong, jlongArray};
use std::panic::{self, AssertUnwindSafe};
use std::ptr;
use voxelvis::{Block, Context, Error, Grid, Options};

/// The state behind one Java handle.
struct Solver {
    ctx: Context,
    grid: Grid,
    opts: Options,
}

/// Why a call failed; thrown as a Java exception.
enum Fail {
    /// A Java exception is already pending (from a JNI call).
    Pending,
    Throw(&'static str, String),
}

impl Fail {
    fn arg(msg: impl Into<String>) -> Self {
        Fail::Throw("java/lang/IllegalArgumentException", msg.into())
    }

    fn state(msg: impl Into<String>) -> Self {
        Fail::Throw("java/lang/IllegalStateException", msg.into())
    }
}

impl From<jni::errors::Error> for Fail {
    fn from(e: jni::errors::Error) -> Self {
        match e {
            jni::errors::Error::JavaException => Fail::Pending,
            e => Fail::Throw("java/lang/RuntimeException", format!("JNI: {e}")),
        }
    }
}

impl From<Error> for Fail {
    fn from(e: Error) -> Self {
        match e {
            Error::NotInitialized | Error::DimsChanged { .. } | Error::OptionsChanged => Fail::state(e.to_string()),
            e => Fail::arg(e.to_string()),
        }
    }
}

/// Run `f`, turning failures and panics into a pending Java exception and `fallback`.
fn guard<T>(env: &mut JNIEnv, fallback: T, f: impl FnOnce(&mut JNIEnv) -> Result<T, Fail>) -> T {
    let fail = match panic::catch_unwind(AssertUnwindSafe(|| f(&mut *env))) {
        Ok(Ok(value)) => return value,
        Ok(Err(fail)) => fail,
        Err(payload) => {
            let msg = payload
                .downcast_ref::<&str>()
                .map(|s| s.to_string())
                .or_else(|| payload.downcast_ref::<String>().cloned())
                .unwrap_or_else(|| "unknown panic".to_string());
            Fail::Throw("java/lang/RuntimeException", format!("VoxelVis panicked: {msg}"))
        }
    };
    if let Fail::Throw(class, msg) = fail
        && !env.exception_check().unwrap_or(true)
    {
        let _ = env.throw_new(class, msg);
    }
    fallback
}

fn solver<'a>(handle: jlong) -> Result<&'a mut Solver, Fail> {
    // SAFETY: the Java side passes only handles from `nativeCreate` that it has
    // not destroyed yet, and never uses one handle from two threads at once.
    unsafe { (handle as *mut Solver).as_mut() }.ok_or_else(|| Fail::state("solver handle is null"))
}

fn block(faces: i8) -> Block {
    Block::from_faces(faces as u8)
}

/// `long nativeCreate(int sizeX, int sizeY, int sizeZ, int closedSides, int threads)`
/// (`closedSides`: `Faces` bitmask; `threads`: `<= 0` uses all cores).
#[unsafe(no_mangle)]
pub extern "system" fn Java_de_steamwar_visibility_VoxelVisSolver_nativeCreate(
    mut env: JNIEnv,
    _class: JClass,
    size_x: jint,
    size_y: jint,
    size_z: jint,
    closed_sides: jint,
    threads: jint,
) -> jlong {
    guard(&mut env, 0, |_| {
        if size_x <= 0 || size_y <= 0 || size_z <= 0 {
            return Err(Fail::arg(format!("region size {size_x}x{size_y}x{size_z} must be positive")));
        }
        let dims = [size_x as usize, size_y as usize, size_z as usize];
        let grid = Grid::empty(dims)?;

        let mut opts = Options::default();
        opts.closed_sides = closed_sides as u8;
        if threads > 0 {
            opts.threads = threads as usize;
        }
        let solver = Box::new(Solver { ctx: Context::new(), grid, opts });
        Ok(Box::into_raw(solver) as jlong)
    })
}

/// `void nativeDestroy(long handle)`
#[unsafe(no_mangle)]
pub extern "system" fn Java_de_steamwar_visibility_VoxelVisSolver_nativeDestroy(mut env: JNIEnv, _class: JClass, handle: jlong) {
    guard(&mut env, (), |_| {
        if handle != 0 {
            // SAFETY: created by `Box::into_raw` in `nativeCreate`, destroyed once.
            drop(unsafe { Box::from_raw(handle as *mut Solver) });
        }
        Ok(())
    })
}

/// `long[] nativeSolve(long handle, byte[] faces, long[] allowed)` (nullable `allowed` bitset).
#[unsafe(no_mangle)]
pub extern "system" fn Java_de_steamwar_visibility_VoxelVisSolver_nativeSolve(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    faces: JByteArray,
    allowed: JLongArray,
) -> jlongArray {
    guard(&mut env, ptr::null_mut(), |env| {
        let s = solver(handle)?;
        let len = s.grid.len();

        let got = env.get_array_length(&faces)? as usize;
        if got != len {
            return Err(Fail::arg(format!("faces has {got} cells, the region {len}")));
        }
        let mut buf = vec![0i8; len];
        env.get_byte_array_region(&faces, 0, &mut buf)?;

        let allowed_words = if allowed.is_null() {
            None
        } else {
            let mut words = vec![0i64; env.get_array_length(&allowed)? as usize];
            env.get_long_array_region(&allowed, 0, &mut words)?;
            Some(words.into_iter().map(|w| w as u64).collect::<Vec<u64>>())
        };

        for (b, &f) in s.grid.blocks_mut().iter_mut().zip(&buf) {
            *b = block(f);
        }
        let mask = match &allowed_words {
            None => s.ctx.run(&s.grid, &s.opts)?,
            Some(words) => s.ctx.run_allowed(&s.grid, &s.opts, words)?,
        };

        let mut words = vec![0i64; len.div_ceil(64)];
        for (i, _) in mask.iter().enumerate().filter(|&(_, &v)| v != 0) {
            words[i / 64] |= 1 << (i % 64);
        }
        let out = env.new_long_array(words.len() as jint)?;
        env.set_long_array_region(&out, 0, &words)?;
        Ok(out.into_raw())
    })
}

/// `int[] nativeUpdate(long handle, int[] cells, byte[] faces)` -> newly visible cell indices.
#[unsafe(no_mangle)]
pub extern "system" fn Java_de_steamwar_visibility_VoxelVisSolver_nativeUpdate(
    mut env: JNIEnv,
    _class: JClass,
    handle: jlong,
    cells: JIntArray,
    faces: JByteArray,
) -> jintArray {
    guard(&mut env, ptr::null_mut(), |env| {
        let s = solver(handle)?;
        let len = s.grid.len();

        let n = env.get_array_length(&cells)? as usize;
        let got = env.get_array_length(&faces)? as usize;
        if got != n {
            return Err(Fail::arg(format!("{n} cells but {got} faces")));
        }
        let mut cell_buf = vec![0i32; n];
        let mut face_buf = vec![0i8; n];
        env.get_int_array_region(&cells, 0, &mut cell_buf)?;
        env.get_byte_array_region(&faces, 0, &mut face_buf)?;

        if let Some(&bad) = cell_buf.iter().find(|&&c| c < 0 || c as usize >= len) {
            return Err(Fail::arg(format!("cell {bad} outside the region of {len} cells")));
        }
        let removed: Vec<usize> = cell_buf.iter().map(|&c| c as usize).collect();
        let old: Vec<Block> = removed.iter().map(|&c| s.grid.blocks()[c]).collect();
        for (&c, &f) in removed.iter().zip(&face_buf) {
            s.grid.blocks_mut()[c] = block(f);
        }

        let delta = match s.ctx.update_delta(&s.grid, &s.opts, &removed) {
            Ok(delta) => delta,
            Err(e) => {
                // Keep the grid matching the context's last answer.
                for (&c, &b) in removed.iter().zip(&old) {
                    s.grid.blocks_mut()[c] = b;
                }
                return Err(e.into());
            }
        };

        let visible: Vec<i32> = delta.iter().map(|&g| g as i32).collect();
        let out = env.new_int_array(visible.len() as jint)?;
        env.set_int_array_region(&out, 0, &visible)?;
        Ok(out.into_raw())
    })
}
