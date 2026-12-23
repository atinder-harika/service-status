# Why things are the way they are

## Checks on virtual threads
- **Why:** checks ran one after another, so every hanging service delayed all the ones behind it.
- **How:** each check gets its own virtual thread (`HealthCheckService`). A cycle takes about as long as the slowest check.
- **Trade-off:** all checks can reach the database at once, so the connection pool (10) is the real limit when saving.

## Two timeouts, in a fixed order
- **Why:** a 5 s reactive timeout raced the 5 s socket timeout. The losing error was logged as `onErrorDropped`, 754 times in a 44 minute test.
- **How:** the socket timeout stays at 5 s and the reactive one is a 6 s backstop.
- **Test:** the race itself needs a long run to show, so `PostgresRegressionTest` checks the rule that prevents it: a hanging service must end with the socket timeout. With the old timeouts the test fails.

## JWT for writes
- **Why:** it's a status page, so reading is public. Changing the list isn't.
- **How:** `POST /api/auth/token` swaps the admin login for a token that lasts one hour. Writes need its `admin` scope.
- **Trade-off:** one shared admin and one signing secret. A token can't be cancelled before it expires.

## Railway's PostgreSQL instead of Supabase
- **Why:** the free Supabase database was shut down, and its connection pooler needed workarounds.
- **How:** a plain JDBC URL to a database in the same Railway project.
- **Trade-off:** it costs a little every month.

## Memory cap
- **Why:** Railway charges for memory by the hour, and the JVM held 442 MB.
- **How:** a 128 MB heap, Serial GC and only the simpler compiler. The test below peaked at 84 MB of heap.
- **Result:** 239 MB committed on 2026-12-23, which is 46% less.
- **Trade-off:** slower code at high load, which this app doesn't have.

## The old crash is not explained
The first version crashed after a few hours. I compared the old and new code side by side for 44 minutes on 2026-11-26, with a 128 MB heap and 60 services: 30 that answer, 15 that hang and 15 that don't exist.

| | Old | New |
|---|---|---|
| Median time between checks of a service (30 s wanted) | 180 s | 35 s |
| Checks completed | 899 | 4,620 |
| Heap used, start to end | 42 to 30 MB | 41 to 36 MB |
| Threads, start to end | 62 to 95 | 55 to 109 |
| Out of memory | no | no |

Neither version ran out of memory, so this code alone doesn't explain the crash. The Supabase pooler is a suspect, not a confirmed cause. If it happens again, the container leaves a heap dump and GC logs in `/diag`. The current version had run for 12.0 days without a restart on 2026-12-23.

## The outage caused by the word "false"
The Pages deploy step had `cname: false`. The action wrote "false" into the `CNAME` file, so GitHub served the site on a domain called "false" and visitors got "Site not found". Removing the setting fixed it.
