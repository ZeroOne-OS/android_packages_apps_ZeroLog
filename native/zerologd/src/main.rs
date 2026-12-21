// SPDX-FileCopyrightText: 2026 Fakhri Adi Saputra
// SPDX-License-Identifier: Apache-2.0

//! zerologd: read-only Binder daemon supplying non-destructive kernel dmesg snapshots
//! and strictly allowlisted /proc diagnostics to ZeroLog (system_app).

use std::fs::File;
use std::io::Read;
use std::sync::Mutex;

use binder::{BinderFeatures, ExceptionCode, Interface, Status, ThreadState};
use log::{error, info, warn, LevelFilter};
use org_zeroone_zerolog_daemon::aidl::org::zeroone::zerolog::daemon::IZeroLogDaemon::{
    BnZeroLogDaemon, IZeroLogDaemon,
};

const SERVICE: &str = "zerologd";
const DAEMON_VERSION: i32 = 1;
const ROOT_UID: u32 = 0;
const SYSTEM_UID: u32 = 1000;

// Linux syslog(2) action codes (include/linux/syslog.h)
const SYSLOG_ACTION_READ_ALL: libc::c_int = 3;
const SYSLOG_ACTION_SIZE_BUFFER: libc::c_int = 10;

// Safety bounds so neither huge kernel buffers nor Binder transactions can OOM or fail.
const DEFAULT_DMESG_BUF_BYTES: usize = 2 * 1024 * 1024;
const MAX_DMESG_BUF_BYTES: usize = 16 * 1024 * 1024;
const MAX_CHUNK_BYTES: usize = 256 * 1024;
const MAX_NODE_READ_BYTES: usize = 512 * 1024;

struct Daemon {
    snapshot: Mutex<Vec<u8>>,
}

impl Interface for Daemon {}

fn check_caller() -> binder::Result<()> {
    let uid = ThreadState::get_calling_uid();
    if uid != SYSTEM_UID && uid != ROOT_UID {
        warn!("Refusing call from unauthorized uid {uid}");
        return Err(Status::new_exception(ExceptionCode::SECURITY, None));
    }
    Ok(())
}

fn read_dmesg_raw() -> Result<Vec<u8>, std::io::Error> {
    // SAFETY: SYSLOG_ACTION_SIZE_BUFFER ignores the buffer pointer and length arguments
    // and only queries the kernel printk ring buffer size.
    let size_ret = unsafe {
        libc::syscall(
            libc::SYS_syslog,
            SYSLOG_ACTION_SIZE_BUFFER,
            std::ptr::null_mut::<libc::c_char>(),
            0 as libc::c_int,
        )
    };
    let buf_size = if size_ret > 0 {
        (size_ret as usize).clamp(64 * 1024, MAX_DMESG_BUF_BYTES)
    } else {
        DEFAULT_DMESG_BUF_BYTES
    };

    let mut buf = vec![0u8; buf_size];
    // SAFETY: `buf` is a uniquely owned, valid writable allocation of `buf.len()` bytes
    // (bounded to MAX_DMESG_BUF_BYTES <= i32::MAX), and SYSLOG_ACTION_READ_ALL writes at most
    // `buf.len()` bytes into it.
    let read_ret = unsafe {
        libc::syscall(
            libc::SYS_syslog,
            SYSLOG_ACTION_READ_ALL,
            buf.as_mut_ptr() as *mut libc::c_char,
            buf.len() as libc::c_int,
        )
    };
    if read_ret < 0 {
        return Err(std::io::Error::last_os_error());
    }
    let n = (read_ret as usize).min(buf.len());
    buf.truncate(n);
    Ok(buf)
}

fn resolve_allowlisted_node(key: &str) -> Option<&'static str> {
    match key {
        "version" => Some("/proc/version"),
        "cmdline" => Some("/proc/cmdline"),
        "bootconfig" => Some("/proc/bootconfig"),
        "modules" => Some("/proc/modules"),
        "meminfo" => Some("/proc/meminfo"),
        "vmstat" => Some("/proc/vmstat"),
        "uptime" => Some("/proc/uptime"),
        "loadavg" => Some("/proc/loadavg"),
        "interrupts" => Some("/proc/interrupts"),
        "selinux" => Some("/sys/fs/selinux/enforce"),
        _ => None,
    }
}

fn read_bounded_text(path: &str) -> String {
    let Ok(file) = File::open(path) else {
        return String::new();
    };
    let mut limited = file.take(MAX_NODE_READ_BYTES as u64);
    let mut buf = Vec::new();
    if limited.read_to_end(&mut buf).is_err() {
        return String::new();
    }
    String::from_utf8_lossy(&buf).into_owned()
}

impl IZeroLogDaemon for Daemon {
    fn getVersion(&self) -> binder::Result<i32> {
        Ok(DAEMON_VERSION)
    }

    fn captureDmesgSnapshot(&self) -> binder::Result<i32> {
        check_caller()?;
        match read_dmesg_raw() {
            Ok(bytes) => {
                let len = bytes.len().min(i32::MAX as usize) as i32;
                let mut guard = self.snapshot.lock().unwrap_or_else(|e| e.into_inner());
                *guard = bytes;
                Ok(len)
            }
            Err(err) => {
                warn!("syslog(READ_ALL) failed: {err}");
                Ok(-1)
            }
        }
    }

    fn readDmesgChunk(&self, offset: i32, max_bytes: i32) -> binder::Result<Vec<u8>> {
        check_caller()?;
        if offset < 0 || max_bytes <= 0 {
            return Ok(Vec::new());
        }
        let guard = self.snapshot.lock().unwrap_or_else(|e| e.into_inner());
        let start = offset as usize;
        if start >= guard.len() {
            return Ok(Vec::new());
        }
        let count = (max_bytes as usize).min(MAX_CHUNK_BYTES);
        let end = start.saturating_add(count).min(guard.len());
        Ok(guard[start..end].to_vec())
    }

    fn clearDmesgSnapshot(&self) -> binder::Result<()> {
        check_caller()?;
        let mut guard = self.snapshot.lock().unwrap_or_else(|e| e.into_inner());
        guard.clear();
        guard.shrink_to_fit();
        Ok(())
    }

    fn readKernelNode(&self, key: &str) -> binder::Result<String> {
        check_caller()?;
        let Some(path) = resolve_allowlisted_node(key) else {
            return Err(Status::new_exception(ExceptionCode::ILLEGAL_ARGUMENT, None));
        };
        Ok(read_bounded_text(path))
    }
}

fn main() {
    logger::init(
        logger::Config::default()
            .with_tag_on_device("zerologd")
            .with_max_level(LevelFilter::Info),
    );
    std::panic::set_hook(Box::new(|info| {
        let thread = std::thread::current();
        error!("thread '{}' {info}", thread.name().unwrap_or("<unnamed>"));
    }));

    let daemon = Daemon {
        snapshot: Mutex::new(Vec::new()),
    };
    let binder = BnZeroLogDaemon::new_binder(daemon, BinderFeatures::default());
    binder::ProcessState::set_thread_pool_max_thread_count(2);
    binder::add_service(SERVICE, binder.as_binder()).expect("cannot register zerologd");
    info!("Registered {SERVICE}");
    binder::ProcessState::join_thread_pool();
}
