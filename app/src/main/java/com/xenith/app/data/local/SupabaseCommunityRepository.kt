package com.xenith.app.data.local

import com.xenith.app.BuildConfig
import com.xenith.app.domain.HabitScoreCalculator
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.auth
import io.github.jan.supabase.auth.providers.builtin.Email
import io.github.jan.supabase.postgrest.from
import io.github.jan.supabase.postgrest.postgrest
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.put

@Serializable
data class CommunityProfile(
    @SerialName("user_id") val userId: String,
    @SerialName("friend_code") val friendCode: String,
    @SerialName("display_name") val displayName: String,
)

@Serializable
data class CommunityStats(
    @SerialName("user_id") val userId: String,
    @SerialName("habit_score") val habitScore: Int,
    @SerialName("current_streak") val currentStreak: Int,
    @SerialName("screen_time_minutes") val screenTimeMinutes: Int,
    @SerialName("completed_breaks") val completedBreaks: Int,
    @SerialName("overrides_used") val overridesUsed: Int,
)

@Serializable
data class CommunityFriendRequest(
    val id: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("receiver_id") val receiverId: String,
    val status: String,
)

data class CommunityRequestRow(val request: CommunityFriendRequest, val profile: CommunityProfile)
data class CommunityFriendRow(val profile: CommunityProfile, val stats: CommunityStats)
data class CommunitySnapshot(
    val me: CommunityProfile,
    val myStats: CommunityStats,
    val incoming: List<CommunityRequestRow>,
    val outgoing: List<CommunityRequestRow>,
    val friends: List<CommunityFriendRow>,
)

/** Online repository boundary. Supabase RLS controls which profiles and stats each session receives. */
class SupabaseCommunityRepository(private val database: XenithDatabase) {
    private val client = XenithSupabase.client

    fun currentUserId(): String? = client.auth.currentUserOrNull()?.id

    suspend fun signUp(displayName: String, email: String, password: String) {
        client.auth.signUpWith(Email) {
            this.email = email.trim()
            this.password = password
            data = kotlinx.serialization.json.buildJsonObject {
                put("display_name", displayName.trim())
            }
        }
    }

    suspend fun signIn(email: String, password: String) {
        client.auth.signInWith(Email) {
            this.email = email.trim()
            this.password = password
        }
    }

    suspend fun signOut() = client.auth.signOut()

    suspend fun loadSnapshot(): CommunitySnapshot {
        val userId = currentUserId() ?: error("Sign in to open your community")
        val profiles = client.from("community_profiles").select().decodeList<CommunityProfile>()
        val stats = client.from("community_stats").select().decodeList<CommunityStats>()
        val requests = client.from("friend_requests").select().decodeList<CommunityFriendRequest>()
        val me = profiles.firstOrNull { it.userId == userId } ?: error("Your Xenith profile is not ready yet")
        val byId = profiles.associateBy { it.userId }
        val statsById = stats.associateBy { it.userId }
        val incoming = requests.filter { it.receiverId == userId && it.status == "pending" }
            .mapNotNull { request -> byId[request.senderId]?.let { CommunityRequestRow(request, it) } }
        val outgoing = requests.filter { it.senderId == userId && it.status == "pending" }
            .mapNotNull { request -> byId[request.receiverId]?.let { CommunityRequestRow(request, it) } }
        val friends = requests.filter { it.status == "accepted" }
            .mapNotNull { request ->
                val friendId = when (userId) {
                    request.senderId -> request.receiverId
                    request.receiverId -> request.senderId
                    else -> return@mapNotNull null
                }
                val profile = byId[friendId] ?: return@mapNotNull null
                val friendStats = statsById[friendId] ?: return@mapNotNull null
                CommunityFriendRow(profile, friendStats)
            }
        val ownStats = statsById[userId] ?: error("Your community statistics are not ready yet")
        return CommunitySnapshot(me, ownStats, incoming, outgoing, friends)
    }

    suspend fun syncMyStats() {
        val userId = currentUserId() ?: return
        val today = java.time.LocalDate.now().toString()
        val since = java.time.LocalDate.now().atStartOfDay(java.time.ZoneId.systemDefault())
            .toInstant().toEpochMilli()
        val usage = database.appUsageSessionDao().getByDate(today).sumOf { it.durationMs }
        val completed = database.accountabilityEventDao().countSince("REST_COMPLETED", since)
        val overrides = database.accountabilityEventDao().countSince("EMERGENCY_OVERRIDE_USED", since)
        val score = HabitScoreCalculator.calculate(
            HabitScoreCalculator.DailyInput(completedRests = completed, emergencyOverrides = overrides),
        ).totalScore

        val recentDays = database.appUsageSessionDao().getRecentDateKeys().toSet()
        var streak = 0
        var day = java.time.LocalDate.now()
        if (day.toString() !in recentDays) day = day.minusDays(1)
        while (day.toString() in recentDays && streak < 365) {
            streak++
            day = day.minusDays(1)
        }

        client.from("community_stats").update({
            set("habit_score", score)
            set("current_streak", streak)
            set("screen_time_minutes", (usage / 60_000L).toInt())
            set("completed_breaks", completed)
            set("overrides_used", overrides)
            set("updated_at", java.time.Instant.now().toString())
        }) {
            filter { eq("user_id", userId) }
        }
    }

    suspend fun sendRequest(friendCode: String) {
        require(friendCode.trim().isNotEmpty()) { "Enter a Xenith ID" }
        client.postgrest.rpc(
            "send_friend_request_by_code",
            kotlinx.serialization.json.buildJsonObject { put("p_friend_code", friendCode.trim()) },
        )
    }

    suspend fun respondToRequest(requestId: String, accept: Boolean) {
        client.postgrest.rpc(
            "respond_to_friend_request",
            kotlinx.serialization.json.buildJsonObject {
                put("p_request_id", requestId)
                put("p_accept", accept)
            },
        )
    }
}
