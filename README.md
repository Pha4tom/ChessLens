# ChessLens

Offline Android chess game review app. Pulls games from Chess.com or Lichess (or pasted PGN), runs Stockfish 19 lite locally in a headless WebView, classifies every move with a Chess.com-style 11-label system, and shows a dark dashboard with an eval graph, accuracy report, board replay, and basic training plan.

## Features

- Fetch last 30 games from Chess.com public archives or Lichess NDJSON API (optional Lichess token).
- Paste raw PGN.
- Local SQLite storage: `user_profile`, `games`, `move_analyses`, `eval_cache`.
- Offline Stockfish 19 lite single-threaded WASM (`stockfish-19-lite-single.js` + `.wasm`, ~1.8 MB, downloaded once; falls back to `stockfish-19-asm.js`).
- 11 move labels: Brilliant, Great, Tricky, Book, Best, Excellent, Good, Inaccuracy, Mistake, Miss, Blunder.
- Accuracy uses Lichess/CAPS-style exponential curve (`103.1668100711649 * exp(-0.043544153754487161 * dropPct) - 3.1668100711649`), blended 50/50 between inverse-volatility weighted mean and harmonic mean. Book and forced (1 legal move) positions count as 100% and are excluded from the harmonic drag.
- Rating-aware Expected Points logistic curve (`K = 0.00368208` default, scaled 0.00320–0.00410 by Elo).
- Per-side Game Rating estimator anchored to accuracy, move-quality counts, result, and opponent Elo.
- Interactive board review with last-move highlight, flip, step controls, and move list.

## Engine settings (exact)

- **Fast pass**: depth 13, MultiPV 3, 220 ms cap (`go depth 13 movetime 220`).
- **Best-move shortcut**: if the played move matches MultiPV line 1 (`bestmove`), `evalAfterMover` is reused from `evalBeforeMover` instead of taking the opponent post-move score (eliminates shallow-search noise and fake Great/100% artifacts).
- **Opening book**: contiguous prefix check; once the first non-book move is reached, `inBook` stays `false` for the rest of the game.
- **Deep pass** (`d16` / `d18` selector): re-evaluates only critical moves (inaccuracy/mistake/miss/blunder or `cpLoss >= 60`) at depth 16/18, MultiPV 3, 800 ms cap.
- **Cache**: L1 `LruCache` (full MultiPV) + L2 SQLite `eval_cache` keyed by `engineVersion | mode | fen | depth | multiPv`.
- **Concurrency**: single-threaded worker, 16 MB hash (intentional for tablet thermals/battery).

## Files (`app/src/main/kotlin/com/moh/chesslens/`)

- `Models.kt` — `ChessGame`, `MoveAnalysis` (with `isBookMove`, `isForcedMove`), 11-value `MoveClassification`, `PlayerReport` (with `gameRating`), `Weakness`, `TrainingPlan`.
- `Utils.kt` — theme, formatters, rating-aware `WinProbability`, `OpeningBook`, `AccuracyCalculator` (volatility-weighted + harmonic), `RatingEstimator`, `PgnParser`, `FenUtils`, `EvalGraphUtils`, `FenEvalCache`.
- `DatabaseHelper.kt` — `SQLiteOpenHelper` schema and DAO methods.
- `ChessApiClient.kt` — Chess.com/Lichess fetchers, manual PGN parser, provisional replay.
- `StockfishEngine.kt` — localhost HTTP + WebView bridge, UCI parser, single-pass + targeted deep pass, classification heuristics.
- `UIComponents.kt` — custom vector icons, eval graph with colored dots, accuracy boxes, 11-row + Game Rating table, rating curve, Unicode-piece board.
- `Screens.kt` — Home, Games, Review, Insights screens.
- `MainActivity.kt` — navigation and state wiring.

## Build notes (CodeAssist / Android)

- Min SDK 26, Target SDK 36.
- JitPack required for `com.github.bhlangonijr:chesslib:1.3.7`. Add `https://jitpack.io` under Repositories before adding the dependency.
- `AndroidManifest.xml` needs `INTERNET` permission and `android:usesCleartextTraffic="true"` for the `127.0.0.1` WebView bridge.
- No Room/KSP; plain SQLite keeps CodeAssist builds clean.

## Known limits

- `Tricky (!?)` is heuristic (Good/Excellent sacrifice/threat with non-losing eval), not an official Chess.com clone.
- Insights currently aggregates the active review; it doesn't batch-analyze 20 games in the background yet.
- Single Stockfish worker by design.
- Unicode piece glyphs instead of bundled SVGs.

## Credits

- Stockfish (GPLv3), `nmrugg/stockfish.js` WASM builds.
- `bhlangonijr/chesslib` for board/PGN/SAN handling.
