package com.moh.chesslens

import android.util.LruCache
import androidx.compose.ui.graphics.Color
import com.github.bhlangonijr.chesslib.Board
import com.github.bhlangonijr.chesslib.File
import com.github.bhlangonijr.chesslib.Piece
import com.github.bhlangonijr.chesslib.PieceType
import com.github.bhlangonijr.chesslib.Rank
import com.github.bhlangonijr.chesslib.Side
import com.github.bhlangonijr.chesslib.Square
import com.github.bhlangonijr.chesslib.game.GameResult as ChesslibGameResult
import com.github.bhlangonijr.chesslib.move.MoveList
import com.github.bhlangonijr.chesslib.pgn.PgnHolder
import java.io.File as JavaFile
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

object ChessLensTheme {
    val Background = Color(0xFF0F1116)
    val Surface = Color(0xFF181B22)
    val SurfaceVariant = Color(0xFF232733)
    val Purple = Color(0xFF8A64D6)
    val PurpleDim = Color(0xFF5E4691)
    val Gold = Color(0xFFF7C631)
    val GoldBright = Color(0xFFFFD700)
    val TextPrimary = Color(0xFFF4F6FA)
    val TextSecondary = Color(0xFF8F96A6)
    val Outline = Color(0xFF2B303D)
    val WhiteWin = Color(0xFF81B64C)
    val Draw = Color(0xFF8F96A6)
    val BlackWin = Color(0xFFFA412D)
}

object Formatters {
    fun eval(cp: Int?, mateIn: Int? = null): String {
        mateIn?.let { m -> return if (m > 0) "#$m" else "#-${abs(m)}" }
        cp ?: return "0.00"
        val pawns = cp / 100.0
        return if (pawns >= 0) "+%.2f".format(pawns) else "%.2f".format(pawns)
    }
    fun accuracy(value: Double): String = "%.1f".format(value)
    fun acpl(value: Double): String = "%.1f".format(value)
}

object WinProbability {
    const val K_CLASS = 0.00368208
    const val K_ACC = 0.0030
    private const val K_MIN = 0.0030
    private const val K_MAX = 0.0042
    private const val ELO_MIN = 400.0
    private const val ELO_MAX = 2600.0

    fun kForRating(rating: Int?): Double {
        if (rating == null || rating <= 0) return K_CLASS
        val t = ((rating - ELO_MIN) / (ELO_MAX - ELO_MIN)).coerceIn(0.0, 1.0)
        return K_MIN + t * (K_MAX - K_MIN)
    }

    fun fromEvalClass(cp: Int): Double {
        val c = cp.coerceIn(-4000, 4000)
        return 1.0 / (1.0 + exp(-K_CLASS * c))
    }

    fun fromEvalClass(cp: Int?, mateIn: Int?, rating: Int? = null): Double {
        if (mateIn != null) return if (mateIn > 0) 1.0 else 0.0
        val c = (cp ?: 0).coerceIn(-4000, 4000)
        return 1.0 / (1.0 + exp(-kForRating(rating) * c))
    }

    fun fromEvalAcc(cp: Int): Double {
        val c = cp.coerceIn(-4000, 4000)
        return 1.0 / (1.0 + exp(-K_ACC * c))
    }

    fun fromEvalAcc(cp: Int?, mateIn: Int?): Double {
        if (mateIn != null) return if (mateIn > 0) 1.0 else 0.0
        return fromEvalAcc(cp ?: 0)
    }

    fun fromEval(cp: Int): Double = fromEvalClass(cp)
    fun fromEval(cp: Int?, mateIn: Int?): Double = fromEvalClass(cp, mateIn)
    fun fromEval(cp: Int?, mateIn: Int?, rating: Int?): Double = fromEvalClass(cp, mateIn, rating)

    fun loss(beforeCp: Int, afterCp: Int): Double =
        max(0.0, fromEvalClass(beforeCp) - fromEvalClass(afterCp))

    fun loss(beforeCp: Int?, beforeMate: Int?, afterCp: Int?, afterMate: Int?, rating: Int? = null): Double {
        val b = fromEvalClass(beforeCp, beforeMate)
        val a = fromEvalClass(afterCp, afterMate)
        return max(0.0, b - a)
    }
}

/* OLD OpeningBook, replaced by OpeningBook.kt. Safe to delete this whole block.
object OpeningBook {
    private const val EPD_FIELD_COUNT = 4
    private const val BOOK_HASH_CAPACITY = 4096
    private const val UNKNOWN_OPENING = "Unknown Opening"

    private val namedLines: List<Pair<String, String>> = listOf(
        "Ruy Lopez: Morphy Defense" to "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7",
        "Ruy Lopez: Closed" to "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7 Re1 b5 Bb3 d6 c3 O-O",
        "Ruy Lopez: Exchange" to "e4 e5 Nf3 Nc6 Bb5 a6 Bxc6 dxc6",
        "Ruy Lopez: Berlin Defense" to "e4 e5 Nf3 Nc6 Bb5 Nf6 O-O Nxe4",
        "Ruy Lopez: Steinitz Defense" to "e4 e5 Nf3 Nc6 Bb5 d6 d4 Bd7",
        "Ruy Lopez: Schliemann Gambit" to "e4 e5 Nf3 Nc6 Bb5 f5",
        "Ruy Lopez: Marshall Attack" to "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Be7 Re1 b5 Bb3 O-O c3 d5",
        "Ruy Lopez: Open Variation" to "e4 e5 Nf3 Nc6 Bb5 a6 Ba4 Nf6 O-O Nxe4",
        "Ruy Lopez: Cozio" to "e4 e5 Nf3 Nc6 Bb5 Nge7",
        "Ruy Lopez: Bird" to "e4 e5 Nf3 Nc6 Bb5 Nd4",
        "Ruy Lopez: Classical" to "e4 e5 Nf3 Nc6 Bb5 Bc5",
        "Italian Game: Giuoco Piano" to "e4 e5 Nf3 Nc6 Bc4 Bc5 c3 Nf6 d4",
        "Italian Game: Giuoco Pianissimo" to "e4 e5 Nf3 Nc6 Bc4 Bc5 d3 Nf6 c3 d6",
        "Italian Game: Evans Gambit" to "e4 e5 Nf3 Nc6 Bc4 Bc5 b4 Bxb4 c3",
        "Italian Game: Two Knights" to "e4 e5 Nf3 Nc6 Bc4 Nf6 d3",
        "Italian Game: Fried Liver Attack" to "e4 e5 Nf3 Nc6 Bc4 Nf6 Ng5 d5 exd5 Nxd5 Nxf7",
        "Italian Game: Traxler Counterattack" to "e4 e5 Nf3 Nc6 Bc4 Nf6 Ng5 Bc5",
        "Italian Game: Hungarian Defense" to "e4 e5 Nf3 Nc6 Bc4 Be7",
        "Italian Game: Scotch Gambit" to "e4 e5 Nf3 Nc6 Bc4 Nf6 d4 exd4",
        "Scotch Game: Classical" to "e4 e5 Nf3 Nc6 d4 exd4 Nxd4 Bc5",
        "Scotch Game: Schmidt Variation" to "e4 e5 Nf3 Nc6 d4 exd4 Nxd4 Nf6",
        "Scotch Game: Mieses Variation" to "e4 e5 Nf3 Nc6 d4 exd4 Nxd4 Nf6 Nxc6 bxc6 e5",
        "Scotch Gambit" to "e4 e5 Nf3 Nc6 d4 exd4 Bc4",
        "Four Knights Game: Spanish" to "e4 e5 Nf3 Nc6 Nc3 Nf6 Bb5",
        "Four Knights Game: Scotch" to "e4 e5 Nf3 Nc6 Nc3 Nf6 d4 exd4 Nxd4",
        "Four Knights Game: Italian" to "e4 e5 Nf3 Nc6 Nc3 Nf6 Bc4",
        "Three Knights Game" to "e4 e5 Nf3 Nc6 Nc3 g6",
        "Petrov Defense: Classical" to "e4 e5 Nf3 Nf6 Nxe5 d6 Nf3 Nxe4 d4 d5",
        "Petrov Defense: Stafford Gambit" to "e4 e5 Nf3 Nf6 Nxe5 Nc6 Nxc6 dxc6",
        "Petrov Defense: Three Knights" to "e4 e5 Nf3 Nf6 Nc3 Nc6",
        "Philidor Defense: Exchange" to "e4 e5 Nf3 d6 d4 exd4 Nxd4 Nf6",
        "Philidor Defense: Hanham" to "e4 e5 Nf3 d6 d4 Nd7 Bc4 c6",
        "Philidor Defense: Lion" to "e4 e5 Nf3 d6 d4 Nf6 Nc3 Nbd7",
        "Ponziani Opening" to "e4 e5 Nf3 Nc6 c3 Nf6 d4",
        "Vienna Game" to "e4 e5 Nc3 Nf6 Bc4",
        "Vienna Gambit" to "e4 e5 Nc3 Nf6 f4 d5 fxe5 Nxe4",
        "Vienna Game: Mieses" to "e4 e5 Nc3 Nf6 g3 d5 exd5 Nxd5",
        "King's Gambit Accepted" to "e4 e5 f4 exf4 Nf3 g5 h4",
        "King's Gambit: Modern" to "e4 e5 f4 exf4 Nf3 d5 exd5",
        "King's Gambit Declined: Falkbeer" to "e4 e5 f4 d5 exd5 e4",
        "King's Gambit Declined: Classical" to "e4 e5 f4 Bc5 Nf3 d6",
        "Bishop's Opening" to "e4 e5 Bc4 Nf6 d3 c6 Nf3",
        "Center Game" to "e4 e5 d4 exd4 Qxd4 Nc6 Qe3",
        "Danish Gambit" to "e4 e5 d4 exd4 c3 dxc3 Bc4",
        "Latvian Gambit" to "e4 e5 Nf3 f5",
        "Elephant Gambit" to "e4 e5 Nf3 d5 exd5",
        "Sicilian Defense: Najdorf" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 a6",
        "Sicilian Defense: Dragon" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 g6",
        "Sicilian Defense: Accelerated Dragon" to "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 g6",
        "Sicilian Defense: Hyperaccelerated Dragon" to "e4 c5 Nf3 g6 d4 cxd4 Nxd4 Bg7",
        "Sicilian Defense: Classical" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 Nc6",
        "Sicilian Defense: Scheveningen" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 Nc3 e6",
        "Sicilian Defense: Sveshnikov" to "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 Nf6 Nc3 e5",
        "Sicilian Defense: Kalashnikov" to "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 e5 Nb5 d6",
        "Sicilian Defense: Kan" to "e4 c5 Nf3 e6 d4 cxd4 Nxd4 a6",
        "Sicilian Defense: Taimanov" to "e4 c5 Nf3 e6 d4 cxd4 Nxd4 Nc6",
        "Sicilian Defense: Kan-Taimanov" to "e4 c5 Nf3 e6 d4 cxd4 Nxd4 Nc6 Nc3 Qc7",
        "Sicilian Defense: Four Knights" to "e4 c5 Nf3 e6 d4 cxd4 Nxd4 Nf6 Nc3 Nc6",
        "Sicilian Defense: Rossolimo" to "e4 c5 Nf3 Nc6 Bb5 g6 Bxc6 dxc6",
        "Sicilian Defense: Moscow" to "e4 c5 Nf3 d6 Bb5+ Bd7 Bxd7+ Qxd7",
        "Sicilian Defense: Alapin" to "e4 c5 c3 d5 exd5 Qxd5 d4 Nf6",
        "Sicilian Defense: Alapin Nf6" to "e4 c5 c3 Nf6 e5 Nd5 d4 cxd4",
        "Sicilian Defense: Closed" to "e4 c5 Nc3 Nc6 g3 g6 Bg2 Bg7",
        "Sicilian Defense: Grand Prix Attack" to "e4 c5 Nc3 Nc6 f4 g6 Nf3 Bg7",
        "Sicilian Defense: Smith-Morra Gambit" to "e4 c5 d4 cxd4 c3 dxc3 Nxc3",
        "Sicilian Defense: Wing Gambit" to "e4 c5 b4 cxb4 a3",
        "Sicilian Defense: O'Kelly" to "e4 c5 Nf3 a6 d4 cxd4 Nxd4 Nf6",
        "Sicilian Defense: Lowenthal" to "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 e5",
        "Sicilian Defense: Open" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4",
        "Sicilian Defense: Closed Nf3" to "e4 c5 Nc3 Nc6 Nf3 e6 d4",
        "Sicilian Defense: Maroczy Bind" to "e4 c5 Nf3 Nc6 d4 cxd4 Nxd4 g6 c4",
        "Sicilian Defense: Prins" to "e4 c5 Nf3 d6 d4 cxd4 Nxd4 Nf6 f3",
        "French Defense: Winawer" to "e4 e6 d4 d5 Nc3 Bb4 e5 c5",
        "French Defense: Classical" to "e4 e6 d4 d5 Nc3 Nf6 e5 Nfd7",
        "French Defense: Steinitz" to "e4 e6 d4 d5 Nc3 Nf6 e5 Nfd7 f4 c5",
        "French Defense: Rubinstein" to "e4 e6 d4 d5 Nc3 dxe4 Nxe4 Nd7",
        "French Defense: Tarrasch" to "e4 e6 d4 d5 Nd2 c5 exd5 Qxd5",
        "French Defense: Tarrasch Closed" to "e4 e6 d4 d5 Nd2 Nf6 e5 Nfd7",
        "French Defense: Advance" to "e4 e6 d4 d5 e5 c5 c3 Nc6 Nf3",
        "French Defense: Advance Milner-Barry" to "e4 e6 d4 d5 e5 c5 c3 Nc6 Nf3 Qb6 Bd3 cxd4 cxd4",
        "French Defense: Exchange" to "e4 e6 d4 d5 exd5 exd5 Nf3 Nf6",
        "French Defense: Two Knights" to "e4 e6 Nf3 d5 Nc3 Nf6 e5 Nfd7",
        "French Defense: King's Indian Attack" to "e4 e6 d3 d5 Nd2 Nf6 Ngf3",
        "French Defense: McCutcheon" to "e4 e6 d4 d5 Nc3 Nf6 Bg5 Bb4",
        "Caro-Kann Defense: Classical" to "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Bf5",
        "Caro-Kann Defense: Classical 4...Nd7" to "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Nd7 Nf3 Ngf6",
        "Caro-Kann Defense: Karpov" to "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Nd7",
        "Caro-Kann Defense: Bronstein-Larsen" to "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Nf6 Nxf6+ gxf6",
        "Caro-Kann Defense: Tartakower" to "e4 c6 d4 d5 Nc3 dxe4 Nxe4 Nf6 Nxf6+ exf6",
        "Caro-Kann Defense: Advance" to "e4 c6 d4 d5 e5 Bf5 Nf3 e6",
        "Caro-Kann Defense: Advance Short" to "e4 c6 d4 d5 e5 Bf5 Nf3 e6 Be2 c5 Be3",
        "Caro-Kann Defense: Advance Botvinnik-Carls" to "e4 c6 d4 d5 e5 c5",
        "Caro-Kann Defense: Exchange" to "e4 c6 d4 d5 exd5 cxd5 Bd3 Nc6 c3",
        "Caro-Kann Defense: Panov Attack" to "e4 c6 d4 d5 exd5 cxd5 c4 Nf6 Nc3",
        "Caro-Kann Defense: Two Knights" to "e4 c6 Nf3 d5 Nc3 Bg4 h3 Bxf3 Qxf3",
        "Caro-Kann Defense: Fantasy" to "e4 c6 d4 d5 f3 dxe4 fxe4 e5",
        "Caro-Kann Defense: Gurgenidze" to "e4 c6 d4 d5 Nc3 g6",
        "Scandinavian Defense: Main Line" to "e4 d5 exd5 Qxd5 Nc3 Qa5 d4 Nf6",
        "Scandinavian Defense: Qd6" to "e4 d5 exd5 Qxd5 Nc3 Qd6 d4 Nf6",
        "Scandinavian Defense: Modern" to "e4 d5 exd5 Nf6 d4 Nxd5 Nf3",
        "Scandinavian Defense: Icelandic Gambit" to "e4 d5 exd5 Nf6 c4 e6",
        "Scandinavian Defense: Portuguese" to "e4 d5 exd5 Nf6 d4 Bg4",
        "Pirc Defense: Austrian Attack" to "e4 d6 d4 Nf6 Nc3 g6 f4 Bg7",
        "Pirc Defense: Classical" to "e4 d6 d4 Nf6 Nc3 g6 Nf3 Bg7 Be2 O-O",
        "Pirc Defense: 150 Attack" to "e4 d6 d4 Nf6 Nc3 g6 Be3 Bg7 Qd2",
        "Modern Defense: Standard" to "e4 g6 d4 Bg7 Nc3 d6 f4 Nf6",
        "Modern Defense: Robatsch" to "e4 g6 d4 Bg7 Nf3 d6 c4",
        "Alekhine Defense: Modern" to "e4 Nf6 e5 Nd5 d4 d6 Nf3 dxe5 Nxe5",
        "Alekhine Defense: Four Pawns Attack" to "e4 Nf6 e5 Nd5 d4 d6 c4 Nb6 f4",
        "Alekhine Defense: Exchange" to "e4 Nf6 e5 Nd5 d4 d6 c4 Nb6 exd6",
        "Nimzowitsch Defense" to "e4 Nc6 d4 d5 e5 Bf5",
        "Owen Defense" to "e4 b6 d4 Bb7 Bd3 e6 Nf3",
        "Queen's Gambit Declined: Orthodox" to "d4 d5 c4 e6 Nc3 Nf6 Bg5 Be7",
        "Queen's Gambit Declined: Tartakower" to "d4 d5 c4 e6 Nc3 Nf6 Bg5 Be7 e3 O-O Nf3 h6 Bh4 b6",
        "Queen's Gambit Declined: Exchange" to "d4 d5 c4 e6 Nc3 Nf6 cxd5 exd5 Bg5 c6",
        "Queen's Gambit Declined: Exchange Carlsbad" to "d4 d5 c4 e6 Nc3 Nf6 cxd5 exd5 Bg5 Be7 e3 c6 Bd3",
        "Queen's Gambit Declined: Ragozin" to "d4 d5 c4 e6 Nc3 Nf6 Nf3 Bb4",
        "Queen's Gambit Declined: Vienna" to "d4 d5 c4 e6 Nf3 Nf6 Nc3 dxc4",
        "Queen's Gambit Declined: Tarrasch" to "d4 d5 c4 e6 Nc3 c5 cxd5 exd5",
        "Queen's Gambit Declined: Lasker" to "d4 d5 c4 e6 Nc3 Nf6 Bg5 Be7 e3 O-O Nf3 h6 Bh4 Ne4",
        "Queen's Gambit Declined: Semi-Tarrasch" to "d4 d5 c4 e6 Nc3 Nf6 Nf3 c5",
        "Queen's Gambit Declined: Albin Countergambit" to "d4 d5 c4 e5 dxe5 d4",
        "Queen's Gambit Accepted: Classical" to "d4 d5 c4 dxc4 Nf3 Nf6 e3 e6 Bxc4 c5",
        "Queen's Gambit Accepted: Modern" to "d4 d5 c4 dxc4 e4",
        "Slav Defense: Main Line" to "d4 d5 c4 c6 Nf3 Nf6 Nc3 dxc4 a4 Bf5",
        "Slav Defense: Exchange" to "d4 d5 c4 c6 cxd5 cxd5 Nc3 Nf6 Bf4",
        "Slav Defense: Czech" to "d4 d5 c4 c6 Nf3 Nf6 Nc3 dxc4 a4 Bf5 e3 e6 Bxc4 Bb4",
        "Semi-Slav Defense: Meran" to "d4 d5 c4 c6 Nf3 Nf6 Nc3 e6 e3 Nbd7 Bd3 dxc4 Bxc4 b5",
        "Semi-Slav Defense: Botvinnik" to "d4 d5 c4 c6 Nf3 Nf6 Nc3 e6 Bg5 dxc4 e4",
        "Semi-Slav Defense: Moscow" to "d4 d5 c4 c6 Nf3 Nf6 Nc3 e6 Bg5 h6",
        "Chigorin Defense" to "d4 d5 c4 Nc6 Nc3 Nf6 Nf3",
        "London System: Classical" to "d4 d5 Nf3 Nf6 Bf4 e6 e3 c5 c3 Nc6",
        "London System: Main Line" to "d4 d5 Bf4 Nf6 e3 e6 Nf3 Bd6 Bg3",
        "London System: Jobava" to "d4 d5 Nc3 Nf6 Bf4 c5 e3",
        "London System: Anti-KID" to "d4 Nf6 Bf4 g6 e3 Bg7 Nf3 O-O",
        "Colle System" to "d4 d5 Nf3 Nf6 e3 e6 Bd3 c5 c3 Nc6 Nbd2",
        "Torre Attack" to "d4 d5 Nf3 Nf6 Bg5 e6 e3 c5",
        "Trompowsky Attack" to "d4 Nf6 Bg5 Ne4 Bf4 c5",
        "Trompowsky: 2...d5" to "d4 Nf6 Bg5 d5 e3",
        "Richter-Veresov Attack" to "d4 d5 Nc3 Nf6 Bg5",
        "Stonewall Attack" to "d4 d5 e3 Nf6 Bd3 c5 c3 Nc6 f4",
        "Blackmar-Diemer Gambit" to "d4 d5 e4 dxe4 Nc3 Nf6 f3",
        "King's Indian Defense: Classical" to "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6 Nf3 O-O Be2 e5",
        "King's Indian Defense: Samisch" to "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6 f3 O-O",
        "King's Indian Defense: Four Pawns" to "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6 f4 O-O",
        "King's Indian Defense: Fianchetto" to "d4 Nf6 c4 g6 Nf3 Bg7 g3 O-O Bg2 d6 O-O",
        "King's Indian Defense: Averbakh" to "d4 Nf6 c4 g6 Nc3 Bg7 e4 d6 Be2 O-O Bg5",
        "Grunfeld Defense: Exchange" to "d4 Nf6 c4 g6 Nc3 d5 cxd5 Nxd5 e4 Nxc3 bxc3 Bg7",
        "Grunfeld Defense: Russian System" to "d4 Nf6 c4 g6 Nc3 d5 Nf3 Bg7 Qb3",
        "Grunfeld Defense: Fianchetto" to "d4 Nf6 c4 g6 Nf3 Bg7 g3 d5 Bg2 O-O",
        "Nimzo-Indian Defense: Rubinstein" to "d4 Nf6 c4 e6 Nc3 Bb4 e3 O-O Bd3 d5",
        "Nimzo-Indian Defense: Classical" to "d4 Nf6 c4 e6 Nc3 Bb4 Qc2 O-O a3 Bxc3+ Qxc3",
        "Nimzo-Indian Defense: Samisch" to "d4 Nf6 c4 e6 Nc3 Bb4 a3 Bxc3+ bxc3",
        "Nimzo-Indian Defense: Kasparov" to "d4 Nf6 c4 e6 Nc3 Bb4 Nf3 c5",
        "Nimzo-Indian Defense: Huebner" to "d4 Nf6 c4 e6 Nc3 Bb4 e3 c5 Bd3 Nc6 Nf3 Bxc3+ bxc3",
        "Queen's Indian Defense" to "d4 Nf6 c4 e6 Nf3 b6 g3 Bb7 Bg2 Be7",
        "Bogo-Indian Defense" to "d4 Nf6 c4 e6 Nf3 Bb4+ Bd2 Bxd2+ Qxd2",
        "Catalan Opening: Open" to "d4 Nf6 c4 e6 g3 d5 Bg2 dxc4 Nf3",
        "Catalan Opening: Closed" to "d4 Nf6 c4 e6 g3 d5 Bg2 Be7 Nf3 O-O O-O",
        "Modern Benoni" to "d4 Nf6 c4 c5 d5 e6 Nc3 exd5 cxd5 d6 e4 g6",
        "Benoni Defense: Czech" to "d4 Nf6 c4 c5 d5 e5 Nc3 d6 e4",
        "Benko Gambit" to "d4 Nf6 c4 c5 d5 b5 cxb5 a6",
        "Budapest Gambit" to "d4 Nf6 c4 e5 dxe5 Ng4",
        "Old Indian Defense" to "d4 Nf6 c4 d6 Nc3 e5 Nf3 Nbd7",
        "Dutch Defense: Leningrad" to "d4 f5 g3 Nf6 Bg2 g6 Nf3 Bg7 O-O O-O",
        "Dutch Defense: Stonewall" to "d4 f5 c4 Nf6 g3 e6 Bg2 Be7 Nf3 O-O O-O d5",
        "Dutch Defense: Classical" to "d4 f5 c4 Nf6 g3 e6 Bg2 Be7 Nf3 O-O O-O d6",
        "English Opening: Symmetrical" to "c4 c5 Nf3 Nf6 Nc3 Nc6 g3 d5 cxd5 Nxd5",
        "English Opening: Reversed Sicilian" to "c4 e5 Nc3 Nf6 Nf3 Nc6 g3 d5",
        "English Opening: Four Knights" to "c4 e5 Nc3 Nf6 Nf3 Nc6 e3",
        "English Opening: Botvinnik" to "c4 e5 Nc3 Nc6 g3 g6 Bg2 Bg7 e4 d6 Nge2",
        "English Opening: Anglo-Indian" to "c4 Nf6 Nc3 e6 Nf3 d5 d4 Be7",
        "English Opening: Reversed Dragon" to "c4 e5 Nc3 Nc6 g3 g6 Bg2 Bg7",
        "English Opening: King's English" to "c4 e5 g3 Nf6 Bg2 d5 cxd5 Nxd5",
        "Reti Opening: King's Indian Attack" to "Nf3 d5 g3 Nf6 Bg2 e6 O-O Be7",
        "Reti Opening: Main Line" to "Nf3 d5 c4 d4 e3 Nc6 exd4 Nxd4",
        "Reti Opening: Reversed Slav" to "Nf3 d5 g3 c6 Bg2 Bf5",
        "Reti Opening: Double Fianchetto" to "Nf3 Nf6 g3 g6 Bg2 Bg7 O-O O-O b3",
        "King's Indian Attack" to "Nf3 d5 g3 c5 Bg2 Nc6 O-O e5 d3",
        "Bird Opening" to "f4 d5 Nf3 Nf6 e3 g6 Be2 Bg7",
        "Larsen Opening" to "b3 e5 Bb2 Nc6 e3 Nf6 Bb5",
        "Sokolsky Opening" to "b4 e5 Bb2 Bxb4 Bxe5",
        "Polish Opening" to "b4 d5 Bb2 Nf6 e3",
        "Grob Opening" to "g4 d5 Bg2 Bxg4 c4",
        "Englund Gambit" to "d4 e5 dxe5 Nc6 Nf3 Qe7",
        "Englund Gambit: Hartlaub-Charlick" to "d4 e5 dxe5 d6",
        "Staunton Gambit" to "d4 f5 e4 fxe4 Nc3 Nf6"
    )

    private data class BookIndex(val epds: Set<String>, val namesByEpd: Map<String, String>)

    private val index: BookIndex by lazy { buildIndex() }

    fun epd(fen: String): String = fen.split(" ").take(EPD_FIELD_COUNT).joinToString(" ")

    fun isBookPosition(fenAfter: String): Boolean = index.epds.contains(epd(fenAfter))

    fun isBookMove(sanMovesUpToPly: List<String>): Boolean {
        if (sanMovesUpToPly.isEmpty()) return false
        return try {
            val ml = MoveList()
            ml.loadFromSan(sanMovesUpToPly.joinToString(" "))
            val board = Board()
            ml.forEach { board.doMove(it) }
            isBookPosition(board.fen)
        } catch (_: Exception) { false }
    }

        fun identifyOpening(sanMoves: List<String>): String {
        if (sanMoves.isEmpty()) return UNKNOWN_OPENING
        return try {
            val limit = sanMoves.size.coerceAtMost(18)
            val ml = MoveList()
            ml.loadFromSan(sanMoves.take(limit).joinToString(" "))
            val board = Board()
            var matched = UNKNOWN_OPENING
            for (move in ml) {
                board.doMove(move)
                val name = index.namesByEpd[epd(board.fen)]
                if (name != null) matched = name
            }
            if (matched != UNKNOWN_OPENING) matched
            else when (sanMoves.firstOrNull()) {
                "e4" -> "King's Pawn Opening"
                "d4" -> "Queen's Pawn Opening"
                "c4" -> "English Opening"
                "Nf3" -> "Reti Opening"
                else -> UNKNOWN_OPENING
            }
        } catch (_: Exception) { UNKNOWN_OPENING }
    }


    private fun buildIndex(): BookIndex {
        val epds = HashSet<String>(BOOK_HASH_CAPACITY)
        val names = HashMap<String, String>(BOOK_HASH_CAPACITY)
        epds.add(epd(Board().fen))
        for ((name, line) in namedLines) {
            try {
                val ml = MoveList()
                ml.loadFromSan(line)
                val b = Board()
                for (m in ml) {
                    try { b.doMove(m) } catch (_: Exception) { break }
                    val key = epd(b.fen)
                    epds.add(key)
                    if (!names.containsKey(key)) names[key] = name
                }
            } catch (_: Exception) {}
        }
        return BookIndex(epds, names)
    }
}
*/


object AccuracyCalculator {
    fun perMoveFromEp(epBefore: Double, epAfter: Double): Double {
        val dropPct = max(0.0, (epBefore - epAfter) * 100.0)
        if (dropPct <= 0.0) return 100.0
        if (dropPct >= 46.5) return 0.0
        val base = 1.0 - (dropPct / 46.5)
        return (100.0 * base.pow(4.5)).coerceIn(0.0, 100.0)
    }

        private const val EXP_SCALE = 103.1668
    private const val EXP_DECAY = 0.079
    private const val EXP_OFFSET = 3.1669
    private const val POWER_FLOOR = 8.0
    private const val POWER_MEAN_P = 0.65
        private const val LENGTH_REF_MOVES = 35.0
    private const val LENGTH_SCALE = 1.02
    private const val LENGTH_ALPHA = 0.40
    

    fun perMoveFromLoss(loss: Double): Double {
        val dropPct = max(0.0, loss * 100.0)
        if (dropPct <= 0.0) return 100.0
        return (EXP_SCALE * exp(-EXP_DECAY * dropPct) - EXP_OFFSET).coerceIn(0.0, 100.0)
    }

    fun perMove(evalBeforeCp: Int, evalAfterCp: Int, rating: Int? = null): Double {
        val b = WinProbability.fromEvalAcc(evalBeforeCp)
        val a = WinProbability.fromEvalAcc(evalAfterCp)
        return perMoveFromEp(b, a)
    }

    fun perMove(evalBeforeCp: Int?, mateBefore: Int?, evalAfterCp: Int?, mateAfter: Int?, rating: Int? = null): Double {
        val b = WinProbability.fromEvalAcc(evalBeforeCp, mateBefore)
        val a = WinProbability.fromEvalAcc(evalAfterCp, mateAfter)
        return perMoveFromEp(b, a)
    }

    fun gameAccuracyForSide(allAnalyses: List<MoveAnalysis>, whiteSide: Boolean): Double {
        if (allAnalyses.isEmpty()) return 0.0
        val sideMoves = allAnalyses.filter { (it.ply % 2 == 1) == whiteSide }
        if (sideMoves.none { it.isAnalyzed }) return 0.0
        val counted = sideMoves.filter { it.isAnalyzed && !it.isBookMove && !it.isForcedMove }
        if (counted.isEmpty()) return 100.0
        
        val sum = counted.sumOf { max(it.accuracy, POWER_FLOOR).pow(POWER_MEAN_P) }
        val mean = sum / counted.size
                val raw = mean.pow(1.0 / POWER_MEAN_P).coerceIn(0.0, 100.0)
        val lengthFactor = (counted.size.toDouble() / LENGTH_REF_MOVES).pow(LENGTH_ALPHA)
        return (100.0 - (100.0 - raw) * LENGTH_SCALE * lengthFactor).coerceIn(0.0, 100.0)

    }

    fun gameAccuracy(moves: List<MoveAnalysis>, rating: Int? = null): Double {
        val wrapped = moves.mapIndexed { idx, m -> m.copy(ply = idx + 1) }
        return gameAccuracyForSide(wrapped, whiteSide = true)
    }

    fun acpl(moves: List<MoveAnalysis>): Double {
        val analyzed = moves.filter { it.isAnalyzed }
        if (analyzed.isEmpty()) return 0.0
        val counted = analyzed.filter { !it.isBookMove && !it.isForcedMove }
        val source = if (counted.isNotEmpty()) counted else analyzed
        return source.map { it.cpLoss.coerceIn(0, 1000).toDouble() }.average()
    }
}

object MoveClassifier {
    const val T_EXCELLENT = 0.022
const val T_GOOD = 0.048
const val T_INACCURACY = 0.105
const val T_MISTAKE = 0.200

    fun classify(
        evalBeforeCp: Int?,
        evalAfterCp: Int?,
        isBestMove: Boolean,
        isBookMove: Boolean = false,
        isMissCandidate: Boolean = false,
        rating: Int? = null
    ): MoveClassification {
        if (isBookMove) return MoveClassification.BOOK
        if (isBestMove) return MoveClassification.BEST
        if (isMissCandidate) return MoveClassification.MISS
        val loss = WinProbability.loss(evalBeforeCp ?: 0, evalAfterCp ?: 0)
        return when {
            loss <= T_EXCELLENT -> MoveClassification.EXCELLENT
            loss <= T_GOOD -> MoveClassification.GOOD
            loss <= T_INACCURACY -> MoveClassification.INACCURACY
            loss <= T_MISTAKE -> MoveClassification.MISTAKE
            else -> MoveClassification.BLUNDER
        }
    }
}

object RatingEstimator {
    private const val MIN_RATING = 100
    private const val MAX_RATING = 3200
    private const val DEFAULT_ANCHOR = 1200.0
    private const val PLAYER_WEIGHT = 0.60
    private const val OPPONENT_WEIGHT = 0.40
    private const val BASE_ACC_CENTER = 80.0
    private const val RATING_PER_ACC_POINT = 44.0
    private const val WIN_BONUS = 150.0
    private const val LOSS_PENALTY = -150.0
    private const val BLUNDER_PENALTY = 120.0
    private const val MISS_PENALTY = 35.0
    private const val MAX_DELTA_FROM_ELO = 850.0

    fun estimate(
        accuracy: Double,
        counts: Map<MoveClassification, Int>,
        won: Boolean,
        lost: Boolean,
        opponentRating: Int? = null,
        playerRating: Int? = null
    ): Int {
        val anchor: Double = when {
            playerRating != null && playerRating > 0 && opponentRating != null && opponentRating > 0 ->
                PLAYER_WEIGHT * playerRating + OPPONENT_WEIGHT * opponentRating
            playerRating != null && playerRating > 0 -> playerRating.toDouble()
            opponentRating != null && opponentRating > 0 -> opponentRating.toDouble()
            else -> DEFAULT_ANCHOR
        }
        val resultShift: Double = when {
            won -> WIN_BONUS
            lost -> LOSS_PENALTY
            else -> 0.0
        }
        val blunders = counts[MoveClassification.BLUNDER] ?: 0
        val misses = counts[MoveClassification.MISS] ?: 0
        val movePenalty = (blunders * BLUNDER_PENALTY) + (misses * MISS_PENALTY)
        val accShift: Double = (accuracy - BASE_ACC_CENTER) * RATING_PER_ACC_POINT
        val delta: Double = (accShift + resultShift - movePenalty).coerceIn(-MAX_DELTA_FROM_ELO, MAX_DELTA_FROM_ELO)
        val raw: Double = anchor + delta
        return ((raw / 50.0).roundToInt() * 50).coerceIn(MIN_RATING, MAX_RATING)
    }
}



object PgnParser {
    data class ParsedGame(
        val white: String,
        val black: String,
        val whiteRating: Int?,
        val blackRating: Int?,
        val result: GameResult,
        val timeControl: String,
        val date: String,
        val movesSan: List<String>
    )

    fun parse(pgn: String, tempDir: JavaFile? = null): ParsedGame {
        val dir = tempDir ?: JavaFile(System.getProperty("java.io.tmpdir") ?: ".")
        val tempFile = JavaFile.createTempFile("chesslens_", ".pgn", dir)
        try {
            tempFile.writeText(pgn)
            val holder = PgnHolder(tempFile.absolutePath)
            holder.loadPgn()
            val game = holder.games.firstOrNull() ?: throw IllegalArgumentException("No game found in PGN")
            game.loadMoveText()
            val sanMoves = game.halfMoves.toSanArray().toList()
            val chessLensResult = when (game.result) {
                ChesslibGameResult.WHITE_WON -> GameResult.WHITE_WIN
                ChesslibGameResult.BLACK_WON -> GameResult.BLACK_WIN
                ChesslibGameResult.DRAW -> GameResult.DRAW
                else -> GameResult.UNKNOWN
            }
            val whitePlayer = game.whitePlayer
            val blackPlayer = game.blackPlayer
            val timeControl = try { game.round?.event?.timeControl?.toPGNString() ?: "" } catch (_: Exception) { "" }
            return ParsedGame(
                white = whitePlayer?.name ?: "Unknown",
                black = blackPlayer?.name ?: "Unknown",
                whiteRating = whitePlayer?.elo?.takeIf { it > 0 },
                blackRating = blackPlayer?.elo?.takeIf { it > 0 },
                result = chessLensResult,
                timeControl = timeControl,
                date = game.date ?: "",
                movesSan = sanMoves
            )
        } finally { tempFile.delete() }
    }

    fun extractMoves(pgn: String): List<String> = parse(pgn).movesSan

    fun sanToUci(sanMoves: List<String>): List<String>? {
        if (sanMoves.isEmpty()) return emptyList()
        return try {
            val moveList = MoveList()
            moveList.loadFromSan(sanMoves.joinToString(" "))
            moveList.map { it.toString() }
        } catch (_: Exception) { null }
    }
}

object FenUtils {
    fun sideToMove(fen: String): Side {
        val parts = fen.split(" ")
        return if (parts.getOrNull(1) == "b") Side.BLACK else Side.WHITE
    }

    fun fullMoveNumber(fen: String): Int = fen.split(" ").getOrNull(5)?.toIntOrNull() ?: 1

    fun isMateIn(fen: String): Int? {
        val board = Board()
        board.loadFromFen(fen)
        return if (board.isMated()) 0 else null
    }

    fun materialBalance(fen: String): Int {
        val board = Board()
        board.loadFromFen(fen)
        return materialBalance(board)
    }

    fun materialBalance(board: Board): Int {
        var balance = 0
        for (square in Square.values()) {
            if (square == Square.NONE) continue
            val piece = board.getPiece(square)
            if (piece == Piece.NONE) continue
            val value = pieceValue(piece.pieceType)
            balance += if (piece.pieceSide == Side.WHITE) value else -value
        }
        return balance
    }

    fun pieceValue(type: PieceType): Int = when (type) {
        PieceType.PAWN -> 1
        PieceType.KNIGHT -> 3
        PieceType.BISHOP -> 3
        PieceType.ROOK -> 5
        PieceType.QUEEN -> 9
        else -> 0
    }

    fun pieceValue(piece: Piece): Int = if (piece == Piece.NONE) 0 else pieceValue(piece.pieceType)

    fun isSquareAttackedBy(board: Board, square: Square, bySide: Side): Boolean {
        if (square == Square.NONE) return false
        val targetFile = square.file.ordinal
        val targetRank = square.rank.ordinal
        for (sq in Square.values()) {
            if (sq == Square.NONE) continue
            val piece = board.getPiece(sq)
            if (piece == Piece.NONE || piece.pieceSide != bySide) continue
            val f = sq.file.ordinal
            val r = sq.rank.ordinal
            val df = targetFile - f
            val dr = targetRank - r
            val adf = abs(df)
            val adr = abs(dr)
            when (piece.pieceType) {
                PieceType.PAWN -> {
                    val dir = if (bySide == Side.WHITE) 1 else -1
                    if (adf == 1 && dr == dir) return true
                }
                PieceType.KNIGHT -> if ((adf == 1 && adr == 2) || (adf == 2 && adr == 1)) return true
                PieceType.KING -> if (adf <= 1 && adr <= 1 && (adf + adr) > 0) return true
                PieceType.BISHOP -> if (adf == adr && adf > 0 && isPathClear(board, f, r, df, dr)) return true
                PieceType.ROOK -> if ((df == 0 || dr == 0) && adf + adr > 0 && isPathClear(board, f, r, df, dr)) return true
                PieceType.QUEEN -> {
                    val diagonal = adf == adr && adf > 0
                    val straight = (df == 0 || dr == 0) && adf + adr > 0
                    if ((diagonal || straight) && isPathClear(board, f, r, df, dr)) return true
                }
                else -> Unit
            }
        }
        return false
    }

    private fun isPathClear(board: Board, fromFile: Int, fromRank: Int, df: Int, dr: Int): Boolean {
        val stepFile = when { df > 0 -> 1; df < 0 -> -1; else -> 0 }
        val stepRank = when { dr > 0 -> 1; dr < 0 -> -1; else -> 0 }
        var f = fromFile + stepFile
        var r = fromRank + stepRank
        val endFile = fromFile + df
        val endRank = fromRank + dr
        while (f != endFile || r != endRank) {
            if (f !in 0..7 || r !in 0..7) return false
            val sq = Square.encode(Rank.allRanks[r], File.allFiles[f])
            if (board.getPiece(sq) != Piece.NONE) return false
            f += stepFile
            r += stepRank
        }
        return true
    }
}

object EvalGraphUtils {
    fun toWhitePerspective(analyses: List<MoveAnalysis>, smoothingWindow: Int = 1): List<EvalPoint> {
        if (analyses.isEmpty()) return emptyList()
        val raw = mutableListOf<EvalPoint>()
       raw.add(EvalPoint(ply = 0, evalCp = 0, mateIn = null, winProbWhite = 0.5))
        analyses.sortedBy { it.ply }.forEach { a ->
            val cpMover = a.evalAfterCp ?: 0
            val side = FenUtils.sideToMove(a.fenBefore)
            val whiteMate = if (side == Side.WHITE) a.mateInAfter else a.mateInAfter?.let { -it }
            val whiteCp = when {
                whiteMate != null && whiteMate > 0 -> 800
                whiteMate != null && whiteMate < 0 -> -800
                side == Side.WHITE -> cpMover
                else -> -cpMover
            }
            raw.add(EvalPoint(ply = a.ply, evalCp = whiteCp, mateIn = whiteMate,
                winProbWhite = WinProbability.fromEval(whiteCp, whiteMate)))
        }
        if (smoothingWindow <= 1 || raw.size <= 2) return raw
        return raw.mapIndexed { index, point ->
            val window = raw.subList(max(0, index - smoothingWindow / 2), min(raw.size, index + smoothingWindow / 2 + 1))
            point.copy(evalCp = window.map { it.evalCp }.average().roundToInt())
        }
    }

    fun clampForGraph(cp: Int): Int = cp.coerceIn(-500, 500)
}

class FenEvalCache(maxSize: Int = 512) {
    data class Entry(val bestMoveUci: String, val evalCp: Int, val mateIn: Int? = null)
    private val cache = LruCache<String, Entry>(maxSize)
    fun key(fen: String, depth: Int, multiPv: Int): String = "$fen|d$depth|p$multiPv"
    fun get(fen: String, depth: Int, multiPv: Int): Entry? = cache.get(key(fen, depth, multiPv))
    fun put(fen: String, depth: Int, multiPv: Int, entry: Entry) { cache.put(key(fen, depth, multiPv), entry) }
    fun clear() = cache.evictAll()
}

fun Int.toPawns(): Double = this / 100.0
fun Double.toCp(): Int = (this * 100).roundToInt()

fun GameResult.readable(): String = when (this) {
    GameResult.WHITE_WIN -> "White wins"
    GameResult.BLACK_WIN -> "Black wins"
    GameResult.DRAW -> "Draw"
    GameResult.UNKNOWN -> "Unknown"
}

object GameResultFormatter {
    fun describe(pgn: String, result: GameResult, white: String, black: String): String {
        val wName = white.ifBlank { "White" }
        val bName = black.ifBlank { "Black" }
        val winner = when (result) {
            GameResult.WHITE_WIN -> wName
            GameResult.BLACK_WIN -> bName
            else -> null
        }
        val termLine = pgn.lineSequence()
            .firstOrNull { it.trimStart().startsWith("[Termination \"", ignoreCase = true) }
            ?.substringAfter("\"")
            ?.substringBefore("\"")
            ?.lowercase()
            .orEmpty()

        return when {
            result == GameResult.DRAW -> when {
                "stalemate" in termLine -> "Draw by stalemate"
                "repetition" in termLine -> "Draw by repetition"
                // Checked first: this line also contains "insufficient".
                "timeout" in termLine -> "Draw by timeout vs insufficient material"
                "insufficient" in termLine -> "Draw by insufficient material"
                "50-move" in termLine || "fifty" in termLine -> "Draw by 50-move rule"
                "agreement" in termLine -> "Draw by agreement"
                else -> "Draw"
            }
            winner != null -> when {
                "checkmate" in termLine -> "$winner won by checkmate"
                "resign" in termLine -> "$winner won by resignation"
                "time" in termLine -> "$winner won on time"
                "abandon" in termLine -> "$winner won by abandonment"
                else -> "$winner won"
            }
            else -> ""
        }
    }
}

object MoveCoach {
    private const val CP_TO_PAWNS = 100.0
    private const val MATERIAL_SWING_MIN = 2

    fun explain(move: MoveAnalysis): String {
        val bestSan = formatBestMove(move.fenBefore, move.bestMoveUci.orEmpty())
        val cpDrop = (move.cpLoss / CP_TO_PAWNS)
        val dropText = "%.1f".format(cpDrop)
        val beforeEval = move.evalBeforeCp?.let { "%.1f".format(it / CP_TO_PAWNS) }
        val afterEval = move.evalAfterCp?.let { "%.1f".format(it / CP_TO_PAWNS) }
        val givesCheck = move.san.contains("+") || move.san.contains("#")
        val isCapture = move.san.contains("x")
        val isCastle = move.san.startsWith("O-O")

        if (move.isBookMove) return "Standard opening theory. Keeps development smooth and central control solid."
        if (move.isForcedMove) return "Only legal move in the position."

        if (move.mateInAfter != null && move.mateInAfter > 0 && move.classification == MoveClassification.BEST) {
            return "Forces checkmate in ${move.mateInAfter}! Stay accurate to finish it."
        }
        if (move.mateInBefore != null && move.mateInBefore > 0 && (move.mateInAfter == null || move.mateInAfter <= 0)) {
            return "Missed a forced mate in ${move.mateInBefore}. $bestSan keeps the mating attack."
        }

        val hangHint = detectHungPiece(move.fenAfter, move.uci)
        val captureNote = if (isCapture) "wins material" else if (givesCheck) "gives check and gains tempo" else if (isCastle) "gets your king to safety" else "improves piece activity"

        return when (move.classification) {
            MoveClassification.BRILLIANT ->
                "Brilliant sacrifice! It leaves material en prise while keeping a winning position."
            MoveClassification.GREAT ->
                "Great find — ${move.san} was a key moment."
            MoveClassification.TRICKY ->
                "Tricky tactical try. Not the engine's top choice, so watch for $bestSan ideas."
            MoveClassification.BEST ->
                "Best move. ${move.san} $captureNote and holds the engine's top evaluation."
            MoveClassification.EXCELLENT ->
                "Excellent move — almost identical to the top choice ($bestSan)."
            MoveClassification.GOOD ->
                "Solid move, though $bestSan was slightly sharper (drops $dropText)."
            MoveClassification.INACCURACY ->
                "Small inaccuracy (−$dropText). $bestSan keeps better control."
            MoveClassification.MISTAKE ->
                if (hangHint != null) "Mistake — leaves your $hangHint vulnerable (−$dropText). Try $bestSan instead."
                else "Mistake (−$dropText${if (beforeEval != null && afterEval != null) ", $beforeEval → $afterEval" else ""}). $bestSan was much stronger."
            MoveClassification.MISS ->
                "Missed opportunity! Your opponent left a chance and $bestSan punished it."
            MoveClassification.BLUNDER ->
                if (hangHint != null) "Blunder — hangs your $hangHint (−$dropText)! Play $bestSan instead."
                else "Blunder (−$dropText${if (beforeEval != null && afterEval != null) ", $beforeEval → $afterEval" else ""}). $bestSan saves the position."
            else -> ""
        }
    }

    private fun formatBestMove(fenBefore: String, uci: String): String {
        if (uci.length < 4) return "the top move"
        return try {
            val board = Board().apply { loadFromFen(fenBefore) }
            val match = board.legalMoves().firstOrNull {
                val str = it.toString().lowercase()
                str.startsWith(uci.take(4).lowercase())
            } ?: return uci.take(4)
            val ml = MoveList(fenBefore)
            ml.add(match)
            ml.toSanArray().firstOrNull() ?: uci.take(4)
        } catch (_: Exception) {
            uci.take(4)
        }
    }

    private fun detectHungPiece(fenAfter: String, uci: String): String? {
        if (uci.length < 4) return null
        return try {
            val board = Board().apply { loadFromFen(fenAfter) }
            val dest = Square.fromValue(uci.substring(2, 4).uppercase())
            val piece = board.getPiece(dest)
            val value = FenUtils.pieceValue(piece)
            if (value < MATERIAL_SWING_MIN) return null
            val attackerSide = FenUtils.sideToMove(fenAfter)
            val attacked = FenUtils.isSquareAttackedBy(board, dest, attackerSide)
            if (!attacked) return null
            when (value) {
                9 -> "queen"
                5 -> "rook"
                3 -> if (piece.pieceType.name == "BISHOP") "bishop" else "knight"
                else -> "piece"
            }
        } catch (_: Exception) {
            null
        }
    }
}