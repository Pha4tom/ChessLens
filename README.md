# ChessLens

Offline Android chess game review app. It pulls your games from Chess.com or Lichess (or takes a pasted PGN), runs Stockfish locally on the device, grades every move, and gives you a dark dashboard with an eval graph, accuracy report, board replay, and a basic training plan.

I built this mostly on a Redmi Pad 2 using CodeAssist, so a few implementation choices are shaped around what runs reliably on-device without Gradle/kapt headaches.

## What it does

- Fetch recent games from Chess.com public archives or Lichess NDJSON API (no API key needed; optional token for Lichess).
- Paste raw PGN manually.
- Save games, profile, move analyses, and FEN eval cache in a local SQLite database.
- Run Stockfish 19 lite (WASM) completely offline after the first launch download.
- Classify moves using Chess.com-style Expected Points thresholds:
  - Brilliant, Great, Tricky, Book, Best, Excellent, Good, Inaccuracy, Mistake, Miss, Blunder
- Estimate per-side accuracy (Lichess/CAPS-like exponential curve on win-probability drop) and Game Rating.
- Interactive board review with last-move highlighting, move stepping, flip board, and move list.
- Eval graph split into White/Black advantage with colored dots on key moves.
- Insights screen that builds a simple weakness report and daily training checklist from the current review.

## Engine setup (how the Stockfish bridge works)

Running Stockfish WASM inside a `WebView` from `file://` causes Worker/CORS problems on newer Android WebViews. Instead of fighting that:

1. On first run, the app downloads `stockfish-19-lite-single.js` and `.wasm` (~1.8 MB total) from unpkg/jsDelivr and caches them in `filesDir/stockfish/`. If WASM fails, it falls back to `stockfish-19-asm.js`.
2. It starts a tiny localhost `ServerSocket` on `127.0.0.1` to serve the engine and a bridge HTML page.
3. A headless `WebView` loads the page, spawns a Worker, and exposes a `@JavascriptInterface` (`AndroidBridge`) to send UCI commands and stream `info` / `bestmove` lines back to Kotlin.

### Why it's fast enough on a tablet

The first version took 20–30 seconds per move because it was doing two unbounded `go depth 12` searches per move. Current behavior:

- Evaluates each FEN position once in a single pass (no duplicate post-move search).
- Fast pass: depth 13, MultiPV 3, capped at 220 ms per position (`go depth 13 movetime 220`).
- If the played move matches MultiPV line 1 (`bestmove`), the post-move eval is taken directly from the pre-move score instead of re-searching the opponent's shallow defense (this also stops fake "Great" badges and inflated 100% accuracy).
- Deep pass (only for `d16` / `d18`): re-searches only moves classified as inaccuracy/mistake/miss/blunder or with >= 60 cp loss, at 800 ms cap.
- Contiguous opening book check stops permanently once the game leaves known theory.
- L1 in-memory `LruCache` + L2 SQLite `eval_cache` keyed by engine version, mode, FEN, depth, and MultiPV.

It uses a single-threaded worker and 16 MB hash on purpose—multiple WASM Stockfish instances fight over tablet cores and just turn the back of the device into a hand warmer.

## Project layout

All Kotlin files live in `app/src/main/kotlin/com/moh/chesslens/`:

- `Models.kt` — `ChessGame`, `MoveAnalysis`, `PlayerReport`, `MoveClassification`, `Weakness`, `TrainingPlan`, etc.
- `Utils.kt` — colors, formatting, win probability, Expected Points classifier, accuracy math, `RatingEstimator`, opening book, PGN parser (chesslib), FEN helpers, eval graph conversion, LRU cache.
- `DatabaseHelper.kt` — `SQLiteOpenHelper` with tables for `user_profile`, `games`, `move_analyses`, `eval_cache`.
- `ChessApiClient.kt` — `HttpURLConnection` fetchers for Chess.com/Lichess, manual PGN parser, provisional move replay.
- `StockfishEngine.kt` — WebView + localhost HTTP bridge, UCI parser, two-phase game analysis, targeted deep pass.
- `UIComponents.kt` — custom `ImageVector` icons, eval graph canvas, accuracy boxes, 11-row classification table, rating curve, solid-piece FEN chessboard.
- `Screens.kt` — `HomeScreen`, `GamesListScreen`, `ReviewScreen`, `InsightsScreen`, mock data for offline sample review.
- `MainActivity.kt` — Material 3 dark theme, bottom navigation, state wiring, persistence + cancellation.

## Build / setup notes

- Min SDK: 26, Target SDK: 36.
- Uses `com.github.bhlangonijr:chesslib:1.3.7` from JitPack.
  - If building in CodeAssist: make sure JitPack (`https://jitpack.io`) is added in Repositories, then add `implementation 'com.github.bhlangonijr:chesslib:1.3.7'`.
- Add `INTERNET` permission and `android:usesCleartextTraffic="true"` on `<application>` (needed for the `127.0.0.1` WebView bridge).
- No Room/KSP dependency—uses plain `SQLiteOpenHelper` so it builds cleanly without annotation processor issues.

## Known limitations / things still rough

- `Tricky (!?)` is wired into the report row and model, but currently always counts 0; the heuristic isn't filled in yet.
- Only one Stockfish WebView worker is used. A multi-worker pool was skipped intentionally for heat/battery reasons; it's worth revisiting only if you want a "desktop/tablet turbo" mode.
- Insights currently aggregates from the active review rather than batch-analyzing all 20 fetched games in the background.
- Chessboard pieces use layered Unicode glyphs (`♚♛♜...`) so there are no image asset dependencies. It looks clean at normal sizes, though SVG piece sets would be sharper if bundled later.
- Deep pass at d16/d18 can still take a while on long games if many moves are flagged as critical.

## Credits

- [Stockfish](https://stockfishchess.org/) (GPLv3) — engine WASM builds via `stockfish.js` / `nmrugg` releases.
- [chesslib](https://github.com/bhlangonijr/chesslib) — board state, PGN parsing, SAN/MoveList.
- Jetpack Compose + Material 3.
