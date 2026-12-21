package com.xenith.app.data.local

import android.content.Context
import com.xenith.app.domain.HabitScoreCalculator
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.OtpType
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.auth.user.UserInfo
import io.github.jan.supabase.auth.user.UserSession
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import io.github.jan.supabase.postgrest.rpc
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.LocalDate
import java.time.ZoneId

@Serializable
data class CommunityProfile(
    @SerialName("user_id") val userId: String,
    @SerialName("friend_code") val friendCode: String,
    @SerialName("display_name") val displayName: String,
)

@Serializable
data class CommunityStats(
    @SerialName("user_id") val userId: String,
    @SerialName("habit_score") val habitScore: Int = 100,
    @SerialName("current_streak") val currentStreak: Int = 0,
    @SerialName("screen_time_minutes") val screenTimeMinutes: Int = 0,
    @SerialName("completed_breaks") val completedBreaks: Int = 0,
    @SerialName("overrides_used") val overridesUsed: Int = 0,
)

@Serializable
data class CommunityRequestRow(
    val id: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("receiver_id") val receiverId: String,
    val status: String,
    @SerialName("created_at") val createdAt: String,
)

data class CommunityRequest(val request: CommunityRequestRow, val other: CommunityProfile)
data class CommunityFriend(val profile: CommunityProfile, val stats: CommunityStats)
data class CommunitySnapshot(
    val me: CommunityProfile,
    val myStats: CommunityStats,
    val incoming: List<CommunityRequest>,
    val outgoing: List<CommunityRequest>,
    val friends: List<CommunityFriend>,
)

class SupabaseCommunityRepository(context: Context, private val db: XenithDatabase) {
    private val client = XenithSupabase.client
    private val auth = client.auth
    private val preferences = context.applicationContext.getSharedPreferences("xenith_community", Context.MODE_PRIVATE)

    suspend fun restoreSession(): UserInfo? {
        auth.currentUserOrNull()?.let { return it }
        return try {
        val refreshToken = preferences.getString("refresh_token", null) ?: return null
        auth.refreshSession(refreshToken)
        saveSession(auth.currentSessionOrNull())
        auth.retrieveUserForCurrentSession()
        } catch (_: Exception) {
            preferences.edit().clear().apply()
            null
        }
    }

    suspend fun signUp(email: String, password: String, displayName: String): Boolean {
        require(displayName.trim().length in 1..40) { "Name must be 1–40 characters." }
        auth.signUpWith(Email, redirectUrl = XenithSupabase.AUTH_REDIRECT_URL) {
            this.email = email.trim()
            this.password = password
            data = buildJsonObject { put("display_name", displayName.trim()) }
        }
        saveSession(auth.currentSessionOrNull())
        return auth.currentUserOrNull() != null
    }

    suspend fun signIn(email: String, password: String) {
        auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
        saveSession(auth.currentSessionOrNull())
    }

    suspend fun resendSignUpConfirmation(email: String) {
        require(email.isNotBlank()) { "Enter the email address you registered with." }
        auth.resendEmail(
            type = OtpType.Email.SIGNUP,
            email = email.trim(),
            redirectUrl = XenithSupabase.AUTH_REDIRECT_URL,
        )
    }

    suspend fun signOut() {
        auth.signOut()
        preferences.edit().clear().apply()
    }

    suspend fun loadSnapshot(): CommunitySnapshot {
        val user = auth.currentUserOrNull() ?: error("Sign in to use Community.")
        syncStats(user.id)
        val profiles = client.from("community_profiles").select().decodeList<CommunityProfile>()
        val profileById = profiles.associateBy { it.userId }
        val me = profileById[user.id] ?: error("Your Xenith profile is being created. Refresh in a moment.")
        val requests = client.from("friend_requests").select().decodeList<CommunityRequestRow>()
        val incomingRows = requests.filter { it.receiverId == user.id && it.status == "pending" }
        val outgoingRows = requests.filter { it.senderId == user.id && it.status == "pending" }
        val stats = client.from("community_stats").select().decodeList<CommunityStats>()
        val statsById = stats.associateBy { it.userId }
        val friends = requests.filter { it.status == "accepted" }.mapNotNull { row ->
            val friendId = when (user.id) {
                row.senderId -> row.receiverId
                row.receiverId -> row.senderId
                else -> return@mapNotNull null
            }
            val profile = profileById[friendId] ?: return@mapNotNull null
            CommunityFriend(profile, statsById[friendId] ?: CommunityStats(friendId))
        }.distinctBy { it.profile.userId }
        return CommunitySnapshot(
            me = me,
            myStats = statsById[user.id] ?: CommunityStats(user.id),
            incoming = incomingRows.mapNotNull { row -> profileById[row.senderId]?.let { CommunityRequest(row, it) } },
            outgoing = outgoingRows.mapNotNull { row -> profileById[row.receiverId]?.let { CommunityRequest(row, it) } },
            friends = friends,
        )
    }

    suspend fun sendRequest(friendCode: String) {
        require(friendCode.trim().length == 10) { "Enter the 10-character Xenith ID." }
        client.postgrest.rpc("send_friend_request_by_code", buildJsonObject { put("p_friend_code", friendCode.trim().uppercase()) })
    }

    suspend fun respond(requestId: String, accept: Boolean) {
        client.postgrest.rpc("respond_to_friend_request", buildJsonObject {
            put("p_request_id", requestId)
            put("p_accept", accept)
        })
    }

    private suspend fun syncStats(userId: String) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val todayKey = today.toString()
        val todaySessions = db.appUsageSessionDao().getByDate(todayKey)
        val tracked = db.selectedAppDao().getTrackedPackageNames().toSet()
        val screenMinutes = todaySessions.filter { it.packageName in tracked }.sumOf { it.durationMs }.div(60_000L).toInt()
        val allKeys = db.appUsageSessionDao().getRecentDateKeys().toSet()
        var streak = 0
        var day = if (todayKey in allKeys) today else today.minusDays(1)
        while (day.toString() in allKeys && streak < 365) { streak++; day = day.minusDays(1) }
        val completed = db.accountabilityEventDao().countSince("REST_COMPLETED", today.atStartOfDay(zone).toInstant().toEpochMilli())
        val overrides = db.accountabilityEventDao().countSince("EMERGENCY_OVERRIDE_USED", today.atStartOfDay(zone).toInstant().toEpochMilli())
        val violations = db.accountabilityEventDao().countSince("REST_VIOLATION", today.atStartOfDay(zone).toInstant().toEpochMilli())
        val score = HabitScoreCalculator.calculate(HabitScoreCalculator.DailyInput(
            completedRests = completed,
            restViolations = violations,
            emergencyOverrides = overrides,
        )).totalScore
        client.from("community_stats").upsert(CommunityStats(
            userId = userId,
            habitScore = score,
            currentStreak = streak,
            screenTimeMinutes = screenMinutes,
            completedBreaks = completed,
            overridesUsed = overrides,
        ))
    }

    private fun saveSession(session: UserSession?) {
        preferences.edit().apply {
            if (session == null) remove("refresh_token") else putString("refresh_token", session.refreshToken)
        }.apply()
    }
}
