use crate::config::RateLimits;
use std::{
    collections::{HashMap, VecDeque},
    net::IpAddr,
    sync::{Arc, Mutex},
    time::{Duration, Instant},
};

#[derive(Default)]
struct IpBucket {
    active_conns: usize,
    room_creates: VecDeque<Instant>,
}

#[derive(Clone)]
pub struct IpRateLimiter {
    limits: RateLimits,
    buckets: Arc<Mutex<HashMap<IpAddr, IpBucket>>>,
}

pub struct ConnGuard {
    ip: IpAddr,
    buckets: Arc<Mutex<HashMap<IpAddr, IpBucket>>>,
}

impl Drop for ConnGuard {
    fn drop(&mut self) {
        if let Ok(mut map) = self.buckets.lock()
            && let Some(bucket) = map.get_mut(&self.ip) {
                bucket.active_conns = bucket.active_conns.saturating_sub(1);
                if bucket.active_conns == 0 && bucket.room_creates.is_empty() {
                    map.remove(&self.ip);
                }
            }
    }
}

impl IpRateLimiter {
    pub fn new(limits: RateLimits) -> Self {
        Self {
            limits,
            buckets: Arc::new(Mutex::new(HashMap::new())),
        }
    }

    pub fn limits(&self) -> &RateLimits {
        &self.limits
    }

    pub fn try_acquire_conn(&self, ip: IpAddr) -> Option<ConnGuard> {
        let mut map = self.buckets.lock().ok()?;
        let bucket = map.entry(ip).or_default();
        if bucket.active_conns >= self.limits.max_conns_per_ip {
            return None;
        }
        bucket.active_conns += 1;
        Some(ConnGuard {
            ip,
            buckets: Arc::clone(&self.buckets),
        })
    }

    pub fn check_room_create(&self, ip: IpAddr) -> bool {
        let Ok(mut map) = self.buckets.lock() else {
            return true;
        };
        let now = Instant::now();
        let cutoff = now - Duration::from_secs(60);
        let bucket = map.entry(ip).or_default();
        while bucket.room_creates.front().is_some_and(|&t| t < cutoff) {
            bucket.room_creates.pop_front();
        }
        if bucket.room_creates.len() >= self.limits.max_room_creates_per_min {
            return false;
        }
        bucket.room_creates.push_back(now);
        true
    }
}

pub struct ConnRateLimiter {
    max_input_hz: usize,
    max_control_per_sec: usize,
    input_times: VecDeque<Instant>,
    control_times: VecDeque<Instant>,
}

impl ConnRateLimiter {
    pub fn new(limits: &RateLimits) -> Self {
        Self {
            max_input_hz: limits.max_input_hz,
            max_control_per_sec: limits.max_control_msgs_per_sec,
            input_times: VecDeque::with_capacity(limits.max_input_hz + 4),
            control_times: VecDeque::with_capacity(limits.max_control_msgs_per_sec + 4),
        }
    }

    pub fn check_input(&mut self, now: Instant) -> bool {
        let cutoff = now - Duration::from_secs(1);
        while self.input_times.front().is_some_and(|&t| t < cutoff) {
            self.input_times.pop_front();
        }
        if self.input_times.len() >= self.max_input_hz {
            return false;
        }
        self.input_times.push_back(now);
        true
    }

    pub fn check_control(&mut self, now: Instant) -> bool {
        let cutoff = now - Duration::from_secs(1);
        while self.control_times.front().is_some_and(|&t| t < cutoff) {
            self.control_times.pop_front();
        }
        if self.control_times.len() >= self.max_control_per_sec {
            return false;
        }
        self.control_times.push_back(now);
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use std::net::Ipv4Addr;

    #[test]
    fn ip_conn_and_room_create_limits() {
        let limits = RateLimits {
            max_conns_per_ip: 2,
            max_room_creates_per_min: 3,
            ..RateLimits::default()
        };
        let limiter = IpRateLimiter::new(limits);
        let ip = IpAddr::V4(Ipv4Addr::LOCALHOST);

        let g1 = limiter.try_acquire_conn(ip).expect("conn 1");
        let _g2 = limiter.try_acquire_conn(ip).expect("conn 2");
        assert!(limiter.try_acquire_conn(ip).is_none());
        drop(g1);
        let _g3 = limiter.try_acquire_conn(ip).expect("conn 3 after drop");

        assert!(limiter.check_room_create(ip));
        assert!(limiter.check_room_create(ip));
        assert!(limiter.check_room_create(ip));
        assert!(!limiter.check_room_create(ip));
    }

    #[test]
    fn conn_input_hz_limit() {
        let limits = RateLimits {
            max_input_hz: 5,
            ..RateLimits::default()
        };
        let mut c = ConnRateLimiter::new(&limits);
        let now = Instant::now();
        for _ in 0..5 {
            assert!(c.check_input(now));
        }
        assert!(!c.check_input(now));
        assert!(c.check_input(now + Duration::from_millis(1001)));
    }
}
