# Podslots — Product Requirements Document

**Version:** 1.0 · **Last updated:** 2026-12-10 · **Platform:** Android (native)
**Status:** Approved for implementation

---

## 1. Product Overview

### 1.1 Summary

Podslots is a native Android podcast player that automatically builds dynamic playlists
("Slots") sized to chunks of daily downtime — a 5-hour flight, a 2-hour drive, an hour-long
walk, a wind-down sleep session. The user curates which subscriptions feed each Slot; the app fills the Slot with eligible downloaded episodes to hit a target listening duration. The app is fully local: no accounts, no cloud sync, no backend.

### 1.2 Core use cases

- Long-form listening: thought-provoking episodes queued for a multi-hour flight.
- Current-events listening for a commute-length drive.
- Short, upbeat episodes for a walk.
- Quieter, low-stimulation episodes for falling asleep.

Mood/curation is expressed by the user's choice of source subscriptions (with feed-category and description filtering to assist), not by automated content classification.

### 1.3 Goals (v1)

1. Reliable offline-first podcast library added via RSS URL (plus lightweight text search).
2. Duration-budgeted dynamic playlists that regenerate automatically.
3. Robust download/cache management with user-configurable limits and cellular controls.
4. High-quality playback, including full background playback and per-episode resume.

### 1.4 Non-goals (explicitly out of scope for v1)

- Streaming playback (download-only; avoids network-transition and partial-file issues).
- Playback speed, sleep timer, skip-intro, silence trimming.
- Notifications for newly available episodes.
- Accounts, cloud sync, cross-device state.
- Dark theme, tablet/foldable layouts, localization, crash reporting/analytics.
- Episode-level manual queue editing (queues are auto-generated only).

---

## 2. Platform & Technical Requirements

| Area        | Requirement                                                                         |
| ----------- | ----------------------------------------------------------------------------------- |
| Language/UI | Kotlin; Jetpack Compose with Material 3                                             |
| Min SDK     | API 33 (Android 13); target current stable API                                      |
| Playback    | Media3 / ExoPlayer with foreground-service media playback                           |
| Scheduling  | WorkManager (flexible periodic scheduling, Doze/battery-safe)                       |
| Persistence | Room (subscriptions, episodes, slots, queues, settings)                             |
| Networking  | RSS/Atom feed parsing; episode enclosure downloads; iTunes Search API for discovery |
| Backend     | None. All state is on-device.                                                       |

---

## 3. Key Concepts & Definitions

- **Slot:** a user-created dynamic playlist with a title, a target duration (1 h 00 m–12 h 45 m), and a set of source subscriptions.
- **Queue:** the ordered list of episodes currently assigned to a Slot.
- **Eligible episode:** an episode that is (a) fully downloaded and (b) **not completed**.
  Partially played episodes remain eligible and resume from their saved position.
- **Completed:** an episode whose playback has reached ≥90% of its duration (or its natural end). Once completed, the flag is permanent; the episode is ineligible for all queues and is the first eviction candidate.
- **Partially played:** an episode with a saved position >0 but <90%; evicted after completed episodes, before unplayed ones.
- **Regeneration:** rebuilding a Slot's entire queue from the eligible pool per the algorithm in §5.3.
- **Exhausted:** state of a Slot whose playback has run to the end of its queue, or whose queue is empty. The card shows a **Refill** button instead of the episode preview.
- **Refill:** on-demand, local regeneration of one Slot's queue from the current library
  (no network fetch).
- **Cache:** the set of downloaded episodes, bounded by the user-configured MiB limit.

**Regeneration triggers:**

- **T1** — daily scheduled fetch completes (§5.10).
- **T2** — Settings → Refresh Now (§5.11).
- **T3** — per-Slot Refill tap (§5.1).
- **T4** — an episode is completed while playing in a different Slot (removed from the other Slot's queue and that Slot regenerated).
- **T5** — a Slot is saved after editing its sources or duration (§5.2).
- **T6** — creation of a new Slot (§5.2).

Unsubscribe removes affected queue entries but does not trigger immediate regeneration; the next fetch or refill repopulates.

---

## 4. Information Architecture

Single-activity app; bottom Material navigation bar with three tabs:

1. **Slots** — list of Slot cards; FAB (+) creates; cog icon edits; tap card opens full-screen
   player.
2. **Subscriptions** — grid of show artwork; FAB (+) adds podcasts; tap tile opens detail page; tap episode opens single-episode player.
3. **Settings** — cache size, cellular downloads, daily refresh time, manual refresh.

---

## 5. Functional Requirements

### 5.1 Slots view

- **SL-1** List of all Slots, each in its own section/card, sorted newest-created first, with
  manual reorder (drag) that persists.
- **SL-2** Card header shows: title (free text incl. emoji, ≤50 chars), **target duration**, and
  **actual duration** (sum of queued episode durations). A cog button in the top-right of the header opens editing (§5.2).
- **SL-3** Beneath the header: zebra-striped preview of **up to 5** queued episodes. Each row:
  episode artwork (fallback: show artwork), episode title, author/show name, duration. Preview rows are **not individually selectable** — they are a preview only.
- **SL-4** If the queue is empty: the episode area reads **"No Episodes Available."**
- **SL-5** If the selected total duration is less than the Slot's target, a notice appears at the
  bottom of the preview list explaining why and how short it is, e.g.:
  *"Shorter than target — only 3 h 20 m of eligible episodes are available from the selected
  shows (target: 5 h 0 m; short by 1 h 40 m)."* The notice appears whenever the selection falls below target, regardless of shortfall size. Overshoot within 100–120% shows no notice.
- **SL-6** When the Slot is exhausted (playback finished, or queue empty), the preview list is
  replaced by a **Refill** button. Tapping regenerates the queue locally from the current library; if still empty, "No Episodes Available" and Refill remain.
- **SL-7** Tapping the card (outside the cog) opens the full-screen player starting at the first
  queued episode that is not completed, resuming its saved position if any.

### 5.2 Creating & editing Slots

- **SE-1** FAB (+) on Slots opens the Slot editor:
  - **Title:** text field, 50-character limit, UTF-8 including emoji permitted.
  - **Duration:** two dropdowns — hours (1–12) and minutes (00 / 15 / 30 / 45). Minimum 1 h 00 m,
    Maximum 12 h 45 m.
  - **Sources:** multi-select list of subscriptions, with filters: free-text search over show
    title/author/description, and category chips derived from categories present across the user's subscriptions.
- **SE-2** Saving a new Slot generates its queue immediately (trigger T6).
- **SE-3** Editing (cog button): same form, pre-populated. Changing sources or duration
  regenerates that Slot's queue on save (T5). Title-only changes do not regenerate.
- **SE-4** The editor includes a **Delete** action with a confirmation dialog; deletion removes
  the Slot and its queue (downloaded episodes remain in the cache subject to normal eviction).

### 5.3 Dynamic playlist selection

Selection runs per Slot on each regeneration trigger (§3). It is a bounded, deterministic search over combinations of eligible episodes.

**Step 1 — Build the candidate universe**

- **PG-1** Pool = all episodes from the Slot's source subscriptions that are fully downloaded and not completed, sorted newest-first by publication date. If the pool is empty → empty queue → "No Episodes Available" (SL-4).
- **PG-2** Universe = the first `P` episodes of the pool, where `P = CANDIDATE_UNIVERSE`
  (default **50**). Eligible episodes beyond the newest `P` are not considered for queueing in v1 (bounded computation; documented consequence).

**Step 2 — Generate the candidate pool**

- **PG-3** Generate episode combinations via depth-first search over the universe in newest-first index order, branching include-then-exclude. Every nonempty subset visited is recorded in DFS preorder, which biases candidates toward newer episodes and prefix fills (intentional recency preference).
- **PG-4** **Pruning:** episode durations are positive, so cumulative duration is monotone; any branch exceeding `1.2 × target` is never extended. **No candidate ever exceeds 120% of target.**
- **PG-5** The search stops once `N = MAX_CANDIDATES` (default **500**) combinations have been
  recorded. Total work is bounded by O(P + N).
- **PG-6** Generation is deterministic: identical library state always yields an identical
  candidate list and selection.

**Step 3 — Select**

- **PG-7** **Pass 1 (greedy accept):** iterate candidates in generation order; accept the first
  whose total duration is within **[100%, 120%]** of target.
- **PG-8** **Pass 2 (closest):** if no candidate is in band, select the candidate whose total is
  closest to target **in either direction** (minimum `|total − target|`).
- **PG-9** **Tie-breaks (Pass 2):** (1) smaller absolute difference; (2) candidate containing
  newer episodes (lexicographically smaller universe-index tuple); (3) still tied → prefer the candidate whose total is ≤ target.
- **PG-10** **Fallback (long-episode case):** if the candidate pool is empty — every eligible
  episode individually exceeds 120% of target (e.g., a single episode longer than the target) — select the **newest single episode regardless of duration** and treat the Slot as filled, with no notice.
- **PG-11** No hard cap on queue length; selection is bounded by the duration rules only. Queue items are displayed newest-first; playback order equals display order unless shuffled in the player (PL-6).

**Step 4 — Post-selection**

- **PG-12** If selected total < target → partial-fill notice (SL-5) with actual duration, target,
  and shortfall. If selected total ≥ target (including overshoot up to 120%) → no notice.
- **PG-13** Regeneration replaces the entire queue; previously queued episodes not re-selected simply drop out. Completed episodes are removed and trigger regeneration of every other Slot containing them (T4).

**Configuration constants** (build-level configuration; not user-facing):

| Constant                 | Default             | Purpose                                 |
| ------------------------ | ------------------- | --------------------------------------- |
| `CANDIDATE_UNIVERSE` (P) | 50 episodes         | Bounds the eligible episodes considered |
| `MAX_CANDIDATES` (N)     | 500 combinations    | Hard cap on evaluated combinations      |
| Acceptance band          | 100%–120% of target | Greedy-accept range (Pass 1)            |
| Overshoot hard cap       | 120% of target      | Pruning bound; never exceeded           |

**Reference pseudocode** (illustrative; use integer-safe arithmetic):

```kotlin
const val CANDIDATE_UNIVERSE = 50   // P
const val MAX_CANDIDATES     = 500  // N

fun selectQueue(slot: Slot): List<Episode> {
    val pool = eligibleEpisodes(slot.sources)              // downloaded && !completed
        .sortedByDescending { it.pubDate }
    if (pool.isEmpty()) return emptyList()                 // SL-4

    val universe = pool.take(CANDIDATE_UNIVERSE)
    val T = slot.targetDurationSec
    val candidates = ArrayList<List<Episode>>()

    fun dfs(i: Int, cum: Long, chosen: ArrayList<Episode>) {
        if (candidates.size >= MAX_CANDIDATES) return
        if (chosen.isNotEmpty()) candidates.add(chosen.toList())
        if (i == universe.size) return
        // Include branch; prune beyond 120% overshoot (durations > 0 ⇒ monotone)
        if (cum + universe[i].durationSec * 5 <= T * 6) {  // cum + dur ≤ 1.2·T
            chosen.add(universe[i])
            dfs(i + 1, cum + universe[i].durationSec, chosen)
            chosen.removeAt(chosen.size - 1)
        }
        dfs(i + 1, cum, chosen)                            // Exclude branch
    }
    dfs(0, 0, ArrayList())

    if (candidates.isEmpty()) return listOf(universe.first())   // PG-10 fallback

    for (c in candidates) {                                // PG-7: first in [100%, 120%]
        val total = c.sumOf { it.durationSec }
        if (total >= T && total * 5 <= T * 6) return c
    }

    var best: List<Episode>? = null                        // PG-8/PG-9: closest to target
    for (c in candidates) if (best == null || isBetter(c, best)) best = c
    return best!!
}

fun isBetter(c: List<Episode>, best: List<Episode>): Boolean {
    val dC = abs(sumOf(c) - T); val dB = abs(sumOf(best) - T)
    if (dC != dB) return dC < dB                            // PG-9.1 closest
    if (indexTuple(c) != indexTuple(best))                   // PG-9.2 newer episodes
        return indexTuple(c) < indexTuple(best)
    return sumOf(c) <= T && sumOf(best) > T                  // PG-9.3 prefer undershoot
}
```

### 5.4 Player (full-screen modal)

- **PL-1** Full-screen modal. Layout: large episode artwork (episode-specific preferred, fallback show artwork), episode title and author/show name in large, highly legible, high-contrast type.
- **PL-2** Controls: **Rewind 30 s**, **Play/Pause**, **Fast-forward 30 s**, plus **Previous** and
  **Next** queue buttons. Previous is disabled on the first queue item; Next is disabled on the last.
- **PL-3** Scrubber: draggable; current playback time on the **left**, total duration on the
  **right**.
- **PL-4** Auto-advance to the next queued episode when one finishes. Reaching the end of the queue stops playback and dismisses the modal; the Slot enters the exhausted state (SL-6).
- **PL-5** Playback position is persisted per episode (global, by episode GUID) approximately every 10 s and on pause/seek/exit, and resumes whenever that episode is re-entered — from a Slot or from the Subscriptions detail page.
- **PL-6** **Shuffle toggle** in the player: when enabled, shuffles the upcoming queue (current episode unaffected); default off per session; not persisted across sessions.
- **PL-7** Dismissing the modal explicitly (back gesture / close button) **pauses** playback and
  closes. Backgrounding the app or locking the screen does **not** pause (see §5.5).
- **PL-8** Single-episode mode (opened from a Subscriptions episode): queue of one;
  Previous/Next disabled; on natural end, playback stops and the modal dismisses (mirrors slot behavior).
- **PL-9** Excluded controls: playback speed, sleep timer, skip-intro, silence trimming — not
  present in v1.

### 5.5 Background playback

- **BP-1** Playback continues when the app is backgrounded or the screen is locked, via a Media3 foreground service.
- **BP-2** A media notification (and lock-screen controls) is shown during playback with
  play/pause and skip controls. This is a playback control surface only — no informational notifications.
- **BP-3** Standard audio-focus handling: gain focus on play, pause/duck on loss (calls, alarms); headset button play/pause supported.
- **BP-4** Downloading and playback may proceed concurrently; playback of a partially downloaded episode is never attempted (download-only playback).

### 5.6 Subscriptions view

- **SB-1** Two-column grid of rounded-rect tiles showing **show artwork only**; if artwork is
  unavailable, the tile shows the show's name as text instead.
- **SB-2** Sorted alphabetically by title; vertically scrollable.
- **SB-3** Hard cap of **100 subscriptions**; attempting to add beyond the cap shows an
  explanatory message and blocks the add.
- **SB-4** FAB (+) opens the Add Podcast flow (§5.7). Tapping a tile opens the detail page
  (§5.8).

### 5.7 Adding podcasts

- **AD-1** **By RSS URL (primary):** user pastes a feed URL; the app validates it (reachable,
  parses as a podcast feed with episode enclosures). On success, the subscription is created and the feed fetched. On invalid URL or parse failure, an **error dialog** appears with **Try again** and **Dismiss** options.
- **AD-2** **By search (lightweight discovery):** a text query searches the public iTunes Search API (podcast medium, no API key required). Results show artwork, name, and author; tapping a result subscribes via its provided feed URL. Offline/API failure shows a non-blocking error message.
- **AD-3** Newly added shows fetch metadata immediately; their episodes are eligible for download at the next fetch cycle or via manual download.

### 5.8 Podcast detail page

- **PD-1** Header: show artwork, title, author, description, website link (opens in external
  browser), total episode count, and an **Unsubscribe** button.
- **PD-2** Zebra-striped list of the **10 most recent episodes**; each row: episode artwork icon, title, publication date, duration. A **Load more** button at the bottom appends the next page of 10, repeatedly, until episodes are exhausted.
- **PD-3** Tapping an episode: if not downloaded, download begins first (visible progress state; playback controls enabled once complete), then the single-episode player opens (PL-8). If the cache is at its cap, the manual download is **prevented** with an explanatory message (§5.9). If the download fails, an error message with retry is shown.
- **PD-4** Listening to an episode follows the global completion rule (≥90% → completed,
  ineligible for queues, first eviction tier).
- **PD-5** **Unsubscribe:** confirmation dialog stating that all episodes from the show will be
  deleted and removed from Slot queues. On confirm: delete the subscription and its episodes, remove its episodes from all Slot queues, and delete cached audio. No immediate queue regeneration (next fetch/refill repopulates).

### 5.9 Downloads & cache management

- **DC-1** Playback is **download-only**; no streaming in v1.
- **DC-2** The cache limit is user-configurable (Settings); total downloaded audio never exceeds it.
- **DC-3** **Automatic downloads** (at each fetch): all new episodes from all subscriptions are downloaded, **newest-first priority** ("strict newest wins").
- **DC-4** **Eviction order** when space is needed: (1) completed episodes (≥90% played),
  (2) partially played episodes, (3) oldest unplayed. Within each tier, evict oldest-downloaded first.
- **DC-5** If a single new episode exceeds the entire cache limit, its automatic download is
  skipped (retried at a later fetch if the limit changes).
- **DC-6** **Cellular policy:** when "download over cellular" is off, episode downloads occur only over WiFi; transfers are deferred until WiFi is available. Feed metadata refreshes are permitted on any connection.
- **DC-7** When the cache is at its cap, **manual** downloads (PD-3) are prevented with a message directing the user to increase the cache limit or free space.
- **DC-8** Downloads that fail or are interrupted (app kill, network loss) are marked failed and retried at the next fetch or manual retry.

### 5.10 Scheduled refresh pipeline

At the user-selected time each day — **whether the app is in the foreground or background**:

- **RF-1** Fetch all subscription feeds (metadata + episode lists).
- **RF-2** Download all new episodes per §5.9 (newest-first, cache enforcement, cellular policy).
- **RF-3** Regenerate every Slot's queue from what is now available (T1).
- **RF-4** Scheduling uses WorkManager flexible periodic scheduling (24 h). If the device is off or asleep at the scheduled time, the run occurs at the **next wake**. Missed runs are not queued multiple times — one catch-up run.
- **RF-5** Feed fetch failures for individual shows are skipped and retried at the next run; they do not block the pipeline.

### 5.11 Settings

- **ST-1** **Download cache size:** slider in MiB. Bounds derive from available device storage:
  min 256 MiB, max = current available internal storage, step 256 MiB, default 1024 MiB. Changing the limit immediately triggers cache enforcement (§5.9 DC-4).
- **ST-2** **Download over cellular:** toggle, **default off**.
- **ST-3** **Daily refresh time:** Material time picker; stored as local wall-clock time; drives
  RF scheduling.
- **ST-4** **Refresh Now:** button running the full pipeline immediately (fetch → download per policy → regenerate all queues), with a progress indicator and a completion snackbar.
- **ST-5** No other settings in v1 (no notifications config, no theme, no playback defaults).

---

## 6. Data Model (Room)

| Entity             | Key fields                                                                                                                                                                                                                         | Notes                                                     |
| ------------------ | ---------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | --------------------------------------------------------- |
| `Subscription`     | id, feedUrl (unique), title, author, description, artworkUrl, websiteUrl, category, subscribedAt, lastFetchedAt                                                                                                                    | Category from feed metadata                               |
| `Episode`          | id, subscriptionId (FK), guid (unique), title, pubDate, durationSec, enclosureUrl, artworkUrl (nullable), downloadStatus (NOT_DOWNLOADED / QUEUED / DOWNLOADING / DOWNLOADED / FAILED), downloadedAt, positionMs, completed (bool) | Playback state is global per episode, shared across Slots |
| `Slot`             | id, title, targetDurationSec, createdAt, sortOrder, exhausted (bool)                                                                                                                                                               |                                                           |
| `SlotSubscription` | slotId, subscriptionId                                                                                                                                                                                                             | Join table for sources                                    |
| `SlotQueueItem`    | id, slotId, episodeId (FK), positionInQueue                                                                                                                                                                                        | Rebuilt wholesale on regeneration                         |
| `AppSettings`      | cacheLimitMiB, cellularDownloadsEnabled, refreshTimeLocal                                                                                                                                                                          | Single-row table                                          |

---

## 7. UI & Design Requirements

- **UD-1** Material 3, light theme only for v1; crisp, high-contrast typography.
- **UD-2** Zebra striping (alternating row tints) on all episode lists (Slot previews, show detail episodes).
- **UD-3** Player title/author rendered in large headline-scale type, legible at a glance.
- **UD-4** FAB (+) on Slots and Subscriptions tabs only; Settings has no FAB.
- **UD-5** Cog (edit) button pinned top-right of each Slot card's title bar.
- **UD-6** Touch targets ≥48 dp; content descriptions on all icon buttons; artwork placeholders where images fail.
- **UD-7** Emoji render correctly in Slot titles (system font fallback).

---

## 8. Edge Cases & Error Handling

| Situation                                                  | Behavior                                                                             |
| ---------------------------------------------------------- | ------------------------------------------------------------------------------------ |
| Invalid RSS URL / non-podcast feed                         | Error dialog: Try again / Dismiss                                                    |
| Feed fetch failure at refresh time                         | Skip show; retry next run; stale metadata tolerated                                  |
| Download failure / app kill mid-download                   | Mark FAILED; retry next fetch or manual retry                                        |
| Cache at cap, manual download tapped                       | Blocked with message (increase cache or free space)                                  |
| New episode larger than entire cache                       | Auto-download skipped; manual blocked                                                |
| Slot pool empty                                            | "No Episodes Available" + Refill button                                              |
| Selection falls below target (no combination reached 100%) | Accept closest shorter candidate; partial-fill notice with actual, target, shortfall |
| All eligible episodes individually exceed 120% of target   | Fallback: newest single episode selected regardless of duration; no notice (PG-10)   |
| Eligible pool larger than CANDIDATE_UNIVERSE               | Only the newest P episodes are considered (bounded computation)                      |
| Episode completed in Slot A, queued in Slot B              | Removed from B's queue; B regenerated immediately (T4)                               |
| Artwork unavailable                                        | Episode rows fall back to show artwork; grid tile shows show name                    |
| Search API offline                                         | Non-blocking error message; RSS add still available                                  |
| 101st subscription add                                     | Blocked with cap message                                                             |
| Device off at refresh time                                 | Run at next wake (single catch-up)                                                   |
| Cellular off, no WiFi                                      | Episode downloads deferred; metadata refresh allowed                                 |
| Audio focus loss (call/alarm)                              | Pause per focus rules; resume on regain if user resumes                              |
| Slot edited to have no eligible content                    | "No Episodes Available" + Refill                                                     |

---

## 9. Acceptance Criteria (testable)

1. Given enough eligible content, the selection lands within [100%, 120%] of target whenever any generated candidate is in band, and the **first** such candidate in generation order is chosen.
2. When no candidate is in band, the candidate **closest to target** is chosen (shorter or
   longer); selection never exceeds 120% of target.
3. Selection is deterministic: identical library state produces identical queues across
   regenerations and app restarts.
4. When selected total < target, the partial-fill notice shows actual duration, target, and
   shortfall; when selected total ≥ target, no notice appears.
5. When every eligible episode individually exceeds 120% of target, the newest single episode is selected and the Slot is treated as filled (no notice).
6. Only fully downloaded, non-completed episodes are eligible; completed episodes are never re-queued.
7. Completing an episode played in Slot A removes it from Slot B's queue and regenerates B's queue immediately.
8. At the scheduled time (or next wake after a miss), the pipeline refreshes all feeds, downloads new episodes newest-first under the cache cap, and regenerates all queues.
9. Cache never exceeds the configured MiB limit; eviction order is completed → partially played → oldest unplayed.
10. With cellular downloads off, no episode audio is transferred without WiFi; feed metadata still refreshes.
11. Manual download is blocked with a message when the cache is at its cap.
12. Player: explicit dismissal pauses; backgrounding/lock screen continues playback via
    notification controls; playback position resumes per episode everywhere.
13. When a Slot's playback reaches the end of its queue, playback stops, the modal dismisses, and the card shows Refill; Refill regenerates locally without a network fetch.
14. Unsubscribe shows a confirmation, deletes the show's episodes, removes them from Slot queues, and leaves the app consistent.
15. Add flow: invalid URL → error dialog with retry/dismiss; valid URL or search result →
    subscription created and feed fetched.
16. Subscriptions grid is alphabetical, two-column, icon-only (name fallback), capped at 100; Slot title accepts ≤50 chars including emoji; duration pickers constrained to 1–12 h and 15-minute increments; manual Slot reordering persists.

---

## Appendix A — Resolved Design Decisions

| #    | Decision                                 | Resolution                                                                                                         |
| ---- | ---------------------------------------- | ------------------------------------------------------------------------------------------------------------------ |
| A-1  | Slot lifecycle                           | Editing includes Delete with confirmation (§5.2 SE-4)                                                              |
| A-2  | Lightweight discovery                    | Public iTunes Search API, no key; degrades gracefully offline (§5.7 AD-2)                                          |
| A-3  | Eligibility of partially played episodes | Eligible; resume from saved position; only ≥90%-completed excluded (§3)                                            |
| A-4  | Cache slider bounds                      | Min 256 MiB, max = available device storage, step 256 MiB, default 1024 MiB (§5.11 ST-1)                           |
| A-5  | Refill vs. Refresh Now                   | Per-Slot Refill is local-only; Settings Refresh Now runs the full pipeline (§5.1 SL-6, §5.11 ST-4)                 |
| A-6  | Shuffle scope                            | Per-session player toggle, default off, not persisted (§5.4 PL-6)                                                  |
| A-7  | Single-episode end behavior              | Stops and dismisses, mirroring Slot behavior (§5.4 PL-8)                                                           |
| A-8  | Cellular policy scope                    | Governs episode audio only; feed metadata refresh allowed on any connection (§5.9 DC-6)                            |
| A-9  | Unsubscribe queue behavior               | Removes queue entries immediately; repopulation deferred to next fetch/refill (§5.8 PD-5)                          |
| A-10 | Duration-fit algorithm                   | **Superseded:** bounded candidate-pool search with greedy accept at 100–120% and closest-to-target fallback (§5.3) |
| A-11 | Edit regeneration                        | Source/duration changes regenerate the queue on save; title-only edits do not (§5.2 SE-3)                          |
| A-12 | Queue length                             | No hard cap; preview capped at 5 rows; length bounded by duration rules (§5.1 SL-3, §5.3 PG-11)                    |

The original A6 edge case (a single episode longer than the target is acceptable when there is no other option) is preserved as the empty-candidate fallback in PG-10.
