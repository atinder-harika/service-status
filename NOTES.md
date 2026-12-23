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
- **Why:** Supabase paused the free database when it wasn't used, and its connection pooler needed workarounds.
- **How:** a plain JDBC URL to a database in the same Railway project.
- **Trade-off:** it costs a little every month.

## Memory cap
- **Why:** Railway charges for memory by the hour, and the JVM held 442 MB.
- **How:** a 128 MB heap, Serial GC and only the simpler compiler. The test below peaked at 84 MB of heap.
- **Result:** 239 MB committed on 2026-12-23, which is 46% less.
- **Trade-off:** slower code at high load, which this app doesn't have.

## Why the first version kept crashing
There were two causes, a year apart.

1. **November 2025: out of memory.** Railway's alerts say "ran out of memory" four times in about four hours, on 4 November 2025. The JVM had no memory limit of its own. Without one, the same app later grew to about 800 MB in two weeks.
2. **November 2026: no database.** Supabase pauses free projects that aren't used, and had paused this one in March. The app needs the database to start, so it stopped within seconds, and Railway gave up after 10 restarts. The metrics from 7 November 2026 show a few kilobytes of traffic and 249 MB of memory, with 8 GB allowed. Starting that version without a database gives the same result: it exits after 6 seconds. The logs from that day are gone, so this one is very likely, not proven.

**What fixed it:** the database moved to Railway on 26 November 2026, and that version then ran for 15 days. The memory cap followed on 11 December, so it can't grow into a limit again. That version ran for 12 days, until the next deploy.

I first looked for a bug in the code, with a 44 minute side-by-side test on 2026-11-26: a 128 MB heap and 60 services, of which 30 answer, 15 hang and 15 don't exist. It didn't reproduce the crash, but it showed how slow the checks were:

| | Old | New |
|---|---|---|
| Median time between checks of a service (30 s wanted) | 180 s | 35 s |
| Checks completed | 899 | 4,620 |
| Heap used, start to end | 42 to 30 MB | 41 to 36 MB |
| Threads, start to end | 62 to 95 | 55 to 109 |

If it ever happens again, the container leaves a heap dump and GC logs in `/diag`.

## A WebSocket for live updates
- **Why:** the server knows when a check finishes, so pages shouldn't have to ask.
- **How:** `StatusSocket` sends each result to every open page. A plain WebSocket is enough, because everyone gets the same messages, so there's no STOMP or message broker. Only my own site may connect.
- **Trade-off:** open pages are kept in one server's memory. A second server would need a shared channel, such as PostgreSQL's `LISTEN/NOTIFY`.

## An app with push alerts
- **App:** a manifest and a service worker, so a phone or PC can install the page. No app store, no second code base.
- **Alerts:** `PushService` sends a Web Push message on a service's second failed check in a row, once per outage. One slow answer doesn't wake anyone up.
- **Empty messages:** the service worker gets the push and asks the API what is down. So nothing needs encrypting, there's no push library, and the news is fresh.
- **Safety:** anyone can subscribe, so the backend only calls the push servers of Google, Mozilla, Apple and Microsoft. The signing key is made on first start and stays in the database.
- **Trade-off:** if the backend itself is down, nobody gets an alert. That would need a second monitor somewhere else.

## The outage caused by the word "false"
The Pages deploy step had `cname: false`. The action wrote "false" into the `CNAME` file, so GitHub served the site on a domain called "false" and visitors got "Site not found". Removing the setting fixed it.
