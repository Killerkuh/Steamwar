# SlopStone service protocol

How servers talk to the SlopStone service. Snapshots are encoded as in `SNAPSHOT.md`.

One request per connection. Each message is a single length-prefixed frame (`i32` body length + body); the service
closes the connection after responding.

- **Request body:** `u8 op` followed by the op's payload.
- **Response body:** `u8 code` — `0` ok (followed by the OK payload), `1` error (`str message`), `2` unknown job.

| op       | Request               | OK response                                                                                                                                                                      |
|----------|-----------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| 1 submit | `i64 ticks`, snapshot | `uuid job`                                                                                                                                                                       |
| 2 status | `uuid job`            | `u8 state` (0 queued, 1 running, 2 done, 3 failed), `i64 ticks_done`, `i64 ticks_total`, `i32 queue_position` (if queued; 1-based, excluding cancelled), `str error` (if failed) |
| 3 fetch  | `uuid job`            | `i64 ticks_run`, snapshot (removes job)                                                                                                                                          |
| 4 cancel | `uuid job`            | empty (stops and removes job)                                                                                                                                                    |

Jobs run FIFO on a fixed worker pool. Cancelled jobs stop at the next tick boundary.
Unfetched results expire after 10 minutes.
