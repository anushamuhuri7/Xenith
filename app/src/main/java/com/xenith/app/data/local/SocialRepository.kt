package com.xenith.app.data.local

data class SocialFriend(
    val name: String,
    val habitScore: Int,
    val streakDays: Int,
    val isLocalSample: Boolean = true,
)

data class SocialGroup(val name: String, val friends: List<SocialFriend>, val isLocalSample: Boolean = true)

/** Replaceable boundary for a future account or cloud backed social implementation. */
interface SocialRepository {
    suspend fun loadGroups(): List<SocialGroup>
    suspend fun addDemoData()
}

class LocalSocialRepository(private val database: XenithDatabase) : SocialRepository {
    override suspend fun loadGroups(): List<SocialGroup> = listOf(
        SocialGroup("Focus Friends", listOf(
            SocialFriend("You", 82, 6),
            SocialFriend("Maya", 91, 12),
            SocialFriend("Leo", 76, 4),
        )),
    )

    override suspend fun addDemoData() {
        val now = System.currentTimeMillis()
        loadGroups().flatMap { it.friends }.forEachIndexed { index, friend ->
            database.accountabilityEventDao().insert(
                AccountabilityEventEntity(
                    eventType = "DEMO_GROUP_MEMBER",
                    wallTimeMs = now - index * 1_000L,
                    elapsedRealtimeMs = 0L,
                    detail = "${friend.name} · score ${friend.habitScore} · ${friend.streakDays} day streak",
                ),
            )
        }
    }
}
