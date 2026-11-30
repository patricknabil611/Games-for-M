package com.example.chess.online

import android.content.Context
import com.example.R
import com.example.online.OperationType
import com.example.online.WeekKeyUtil
import com.example.online.handleFirestoreError
import com.google.firebase.Timestamp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

/**
 * Firestore repository for the dedicated Chess global leaderboard (/chessLeaderboard/{userId}),
 * tracking Wins, Losses, and Draws for Google-authenticated players.
 */
class ChessLeaderboardRepository(
    private val firestore: FirebaseFirestore
) {
    constructor(context: Context) : this(
        FirebaseFirestore.getInstance(
            context.applicationContext.getString(R.string.firestore_database_id)
        )
    )

    private val chessLbCol get() = firestore.collection("chessLeaderboard")

    suspend fun recordOnlineChessResult(
        uid: String,
        nickname: String,
        avatarId: String,
        outcome: ChessMatchOutcome
    ): Result<Unit> {
        if (uid.isBlank()) return Result.failure(IllegalArgumentException("Not signed in"))
        val cleanNick = nickname.trim().take(24).ifBlank { "Player" }
        val cleanAvatar = avatarId.trim().take(64)
        val currentWeek = WeekKeyUtil.currentWeekKey()
        val winDelta = if (outcome == ChessMatchOutcome.WIN) 1L else 0L
        val lossDelta = if (outcome == ChessMatchOutcome.LOSS) 1L else 0L
        val drawDelta = if (outcome == ChessMatchOutcome.DRAW) 1L else 0L

        return try {
            firestore.runTransaction { tx ->
                val ref = chessLbCol.document(uid)
                val snap = tx.get(ref)
                if (!snap.exists()) {
                    tx.set(
                        ref,
                        mapOf(
                            "userId" to uid,
                            "nickname" to cleanNick,
                            "avatarId" to cleanAvatar,
                            "googleLinked" to true,
                            "wins" to winDelta,
                            "losses" to lossDelta,
                            "draws" to drawDelta,
                            "gamesPlayed" to 1L,
                            "weeklyWins" to winDelta,
                            "weeklyLosses" to lossDelta,
                            "weeklyDraws" to drawDelta,
                            "weeklyGamesPlayed" to 1L,
                            "weekKey" to currentWeek,
                            "createdAt" to FieldValue.serverTimestamp(),
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                } else {
                    val existing = parseEntry(snap)
                    val sameWeek = existing?.weekKey == currentWeek
                    val nextWins = (existing?.wins ?: 0L) + winDelta
                    val nextLosses = (existing?.losses ?: 0L) + lossDelta
                    val nextDraws = (existing?.draws ?: 0L) + drawDelta
                    val nextGames = maxOf((existing?.gamesPlayed ?: 0L) + 1L, nextWins + nextLosses + nextDraws)

                    val nextWeeklyWins = (if (sameWeek) (existing?.weeklyWins ?: 0L) else 0L) + winDelta
                    val nextWeeklyLosses = (if (sameWeek) (existing?.weeklyLosses ?: 0L) else 0L) + lossDelta
                    val nextWeeklyDraws = (if (sameWeek) (existing?.weeklyDraws ?: 0L) else 0L) + drawDelta
                    val nextWeeklyGames = maxOf(
                        (if (sameWeek) (existing?.weeklyGamesPlayed ?: 0L) else 0L) + 1L,
                        nextWeeklyWins + nextWeeklyLosses + nextWeeklyDraws
                    )

                    tx.update(
                        ref,
                        mapOf(
                            "nickname" to cleanNick,
                            "avatarId" to cleanAvatar,
                            "wins" to nextWins,
                            "losses" to nextLosses,
                            "draws" to nextDraws,
                            "gamesPlayed" to nextGames,
                            "weeklyWins" to nextWeeklyWins,
                            "weeklyLosses" to nextWeeklyLosses,
                            "weeklyDraws" to nextWeeklyDraws,
                            "weeklyGamesPlayed" to nextWeeklyGames,
                            "weekKey" to currentWeek,
                            "updatedAt" to FieldValue.serverTimestamp()
                        )
                    )
                }
            }.await()
            Result.success(Unit)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            handleFirestoreError(e, OperationType.WRITE, "chessLeaderboard/$uid")
            Result.failure(e)
        }
    }

    fun observeChessLeaderboard(
        myUid: String,
        weekly: Boolean
    ): Flow<ChessLeaderboardSnapshot> = callbackFlow {
        val currentWeek = WeekKeyUtil.currentWeekKey()
        val query = chessLbCol.whereEqualTo("googleLinked", true)
        val registration = query.addSnapshotListener { snapshots, error ->
            if (error != null) {
                handleFirestoreError(error, OperationType.LIST, "chessLeaderboard")
                close(error)
                return@addSnapshotListener
            }

            val allEntries = snapshots?.documents.orEmpty().mapNotNull(::parseEntry)

            val rankedAll = allEntries
                .map { entry ->
                    val sameWeek = entry.weekKey == currentWeek
                    val w = if (weekly) (if (sameWeek) entry.weeklyWins.toInt() else 0) else entry.wins.toInt()
                    val l = if (weekly) (if (sameWeek) entry.weeklyLosses.toInt() else 0) else entry.losses.toInt()
                    val d = if (weekly) (if (sameWeek) entry.weeklyDraws.toInt() else 0) else entry.draws.toInt()
                    val g = maxOf(
                        if (weekly) (if (sameWeek) entry.weeklyGamesPlayed.toInt() else 0) else entry.gamesPlayed.toInt(),
                        w + l + d
                    )
                    val wr = if (g > 0) ((w * 100.0) / g).toInt().coerceIn(0, 100) else 0
                    RankedChessLeaderboardRow(
                        rank = 0,
                        entry = entry,
                        wins = w,
                        losses = l,
                        draws = d,
                        gamesPlayed = g,
                        winRatePercent = wr
                    )
                }
                .filter { row ->
                    if (weekly) row.gamesPlayed > 0 || row.entry.userId == myUid else true
                }
                .sortedWith(
                    compareByDescending<RankedChessLeaderboardRow> { it.wins }
                        .thenByDescending { it.winRatePercent }
                        .thenByDescending { it.draws }
                        .thenByDescending { it.gamesPlayed }
                        .thenBy { it.entry.nickname.lowercase() }
                )
                .mapIndexed { idx, row -> row.copy(rank = idx + 1) }

            val myRow = rankedAll.firstOrNull { it.entry.userId == myUid }
            trySend(
                ChessLeaderboardSnapshot(
                    topEntries = rankedAll.take(100),
                    myRow = myRow,
                    totalPlayers = rankedAll.size
                )
            )
        }
        awaitClose { registration.remove() }
    }

    private fun parseEntry(doc: DocumentSnapshot): ChessLeaderboardEntryDoc? {
        if (!doc.exists()) return null
        val est = DocumentSnapshot.ServerTimestampBehavior.ESTIMATE
        return ChessLeaderboardEntryDoc(
            docId = doc.id,
            userId = doc.getString("userId") ?: doc.id,
            nickname = doc.getString("nickname") ?: "Player",
            avatarId = doc.getString("avatarId").orEmpty(),
            googleLinked = doc.getBoolean("googleLinked") ?: true,
            wins = doc.getLong("wins") ?: 0L,
            losses = doc.getLong("losses") ?: 0L,
            draws = doc.getLong("draws") ?: 0L,
            gamesPlayed = doc.getLong("gamesPlayed") ?: 0L,
            weeklyWins = doc.getLong("weeklyWins") ?: 0L,
            weeklyLosses = doc.getLong("weeklyLosses") ?: 0L,
            weeklyDraws = doc.getLong("weeklyDraws") ?: 0L,
            weeklyGamesPlayed = doc.getLong("weeklyGamesPlayed") ?: 0L,
            weekKey = doc.getString("weekKey") ?: WeekKeyUtil.currentWeekKey(),
            createdAt = doc.getTimestamp("createdAt", est) ?: Timestamp.now(),
            updatedAt = doc.getTimestamp("updatedAt", est) ?: Timestamp.now()
        )
    }
}
