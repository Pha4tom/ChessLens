# ChessLens

Offline Android chess game review app built with Kotlin and Jetpack Compose. Pull games from Chess.com, Lichess, or pasted PGN; analyze them locally with Stockfish 19 lite WASM inside a headless WebView; and review moves on an interactive board with accuracy scores, Game Rating estimates, sound effects, eval graphs, and background batch analysis.
(Ai has been used for math logic and estimating chess.com formulas)

## Features

- **Game import**: Fetch recent games from the Chess.com public archives API or Lichess NDJSON API (optional token), or paste raw PGN directly.
- **Offline Stockfish 19 lite**: Runs `stockfish-19-lite-single.js` + `.wasm` locally via a `127.0.0.1` WebView bridge (with `stockfish-19-asm.js` fallback).
- **11-label move classification**: `Brilliant`, `Great`, `Tricky`, `Book`, `Best`, `Excellent`, `Good`, `Inaccuracy`, `Mistake`, `Miss`, and `Blunder` with flat icon badges and vertical eval bar.
- **Calibrated accuracy & Game Rating**:
  - Expected-points logistic curve (`K = 0.00368208` default, Elo-scaled) paired with a power-mean / exponential accuracy curve tuned against real Chess.com game reviews.
  - Per-side Game Rating estimator factoring in accuracy, move-quality counts, result, and opponent Elo.
- **Background analysis**: Foreground `AnalysisService` (`dataSync`) + `AnalysisManager` keep reviews running with wake-lock and progress notification support.
- **Interactive board & audio**: Bundled 12-piece PNG set (`res/drawable/piece_*.png`), board coordinates, last-move highlights, best-move arrow, flip control, step navigation, and 5 local WAV sound effects (`move`, `capture`, `castle`, `check`, `promote`).
- **Local SQLite storage**: Stores `user_profile`, `games`, `move_analyses`, and `eval_cache` with zero Room/KSP overhead.
- **Multi-depth selector**: Fast pass at `d13` (MultiPV 3, 220 ms cap) plus targeted deep re-analysis at `d16` or `d18` (MultiPV 3, 800 ms cap) on critical moves.

## Calibrated Thresholds & Benchmarks

Thresholds were tuned against real Chess.com game reviews (including decoded `game-review` WebSocket Protobuf payloads covering 337 plies across 4 games):

| Classification | Win-prob loss threshold |
| --- | --- |
| Best / Great / Forced | `0.0000` (best move match / forced line) |
| Excellent | `<= 0.022` |
| Good | `<= 0.048` |
| Inaccuracy | `<= 0.105` |
| Mistake | `<= 0.200` |
| Blunder | `> 0.200` |

> **Note:** On the latest local tablet build, `Utils.kt` uses the tuned constants above (`0.022 / 0.048 / 0.105 / 0.200`, `EXP_DECAY = 0.079`, `POWER_MEAN_P = 0.65`, `RATING_PER_ACC_POINT = 44.0`). Commit your latest `Utils.kt` changes to keep this repo in sync.

**Observed alignment vs. Chess.com (6 games / 12 sides):**
- Accuracy: ~`98%` close (`1.40` pts MAE, `+0.35` bias)
- Move classifications: ~`90–93%` close
- Game Rating: ~`85–88%` close (`~212` Elo MAE across `700–1950`)

## Engine Architecture

- **Fast pass**: `go depth 13 movetime 220`, MultiPV 3.
- **Best-move shortcut**: When the played move matches MultiPV line 1, `evalAfterMover` reuses `evalBeforeMover` to avoid shallow-search horizon noise.
- **Targeted deep pass** (`d16` / `d18`): Re-evaluates critical moves (`Inaccuracy`, `Mistake`, `Miss`, `Blunder`, or `cpLoss >= 60`) at higher depth.
- **Two-tier caching**: L1 `LruCache` (full MultiPV) + L2 SQLite `eval_cache` keyed by `engineVersion | mode | fen | depth | multiPv`.
- **Opening book**: Contiguous prefix matching (`OpeningBook`). Supports dropping in an offline TSV database at `app/src/main/res/raw/openings.tsv` (e.g., generated from [lichess-org/chess-openings](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Flichess-org%2Fchess-openings)) for broad ECO variation coverage.

## Project Structure

```text
app/src/main/
├── AndroidManifest.xml
├── kotlin/com/moh/chesslens/
│   ├── AnalysisManager.kt   # Analysis queue, state, and progress coordination
│   ├── AnalysisService.kt   # Foreground dataSync service for background reviews
│   ├── ChessApiClient.kt    # Chess.com / Lichess API fetchers and PGN import
│   ├── DatabaseHelper.kt    # SQLiteOpenHelper schema and DAO methods
│   ├── MainActivity.kt      # Navigation and app state wiring
│   ├── Models.kt            # Game, move, classification, report, and insight models
│   ├── Screens.kt           # Home, Games, Review, and Insights screens
│   ├── SoundManager.kt      # Local WAV playback helper
│   ├── StockfishEngine.kt   # Localhost HTTP + WebView bridge and UCI parser
│   ├── UIComponents.kt      # Eval bar/graph, board, piece rendering, badges, tables
│   └── Utils.kt             # Theme, OpeningBook, WinProbability, AccuracyCalculator,
│                            # MoveClassifier, RatingEstimator, PgnParser, FenUtils
└── res/
    ├── drawable/            # piece_{w,b}{p,n,b,r,q,k}.png + launcher assets
    └── raw/                 # sound_{move,capture,castle,check,promote}.wav
```

## Build Notes (CodeAssist / Android)

- **SDK**: `compileSdk 36`, `targetSdk 36`, `minSdk 26`, Java 8 language level.
- **Dependencies** (`app/module.toml`):
  - `androidx.activity:activity-compose:1.13.0`
  - `androidx.compose.ui:ui:1.11.2`
  - `androidx.compose.foundation:foundation:1.11.2`
  - `androidx.compose.material3:material3:1.4.0`
  - `com.github.bhlangonijr:chesslib:1.3.7` (requires JitPack: `https://jitpack.io`)
- **Permissions**: `INTERNET`, `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `POST_NOTIFICATIONS`, and `android:usesCleartextTraffic="true"` for the localhost WebView bridge.
- **No Room/KSP**: Uses plain `SQLiteOpenHelper` so builds stay fast and clean in [CodeAssist](https://github.com/Pha4tom/ChessLens).

## Known Limits

- **Not a 1:1 Chess.com clone**: Chess.com's CAPS2 accuracy, Game Rating, and server-side tactical/saturated-eval checks remain proprietary; ChessLens approximates them offline using local Stockfish evaluations and calibrated thresholds.
- **`Tricky (!?)` label**: Heuristic-based rather than an official Chess.com classification ([Chess.com move classification guide](https://support.chess.com/en/articles/8572705-how-are-moves-classified-what-is-a-blunder-or-brilliant-etc)).
- **Saturated evaluations**: In already-decided positions (`|eval| >= ~850 cp`), standard logistic win-probability loss compresses to near zero, so subtle late mistakes may be graded more leniently unless a separate material/tactical check is enabled.

## Credits

- [Stockfish](https://www.google.com/search?q=https%3A%2F%2Fstockfishchess.org%2F) (GPLv3) and [nmrugg/stockfish.js](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fnmrugg%2Fstockfish.js) WASM builds.
- [bhlangonijr/chesslib](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Fbhlangonijr%2Fchesslib) for board, PGN, and SAN handling.
- [lichess-org/chess-openings](https://www.google.com/search?q=https%3A%2F%2Fgithub.com%2Flichess-org%2Fchess-openings) (CC0) for optional offline ECO opening data.
