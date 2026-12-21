package com.xenith.app.data.local

import com.xenith.app.domain.HabitScoreCalculator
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
)

@Serializable
    val id: String,
    @SerialName("sender_id") val senderId: String,
    @SerialName("receiver_id") val receiverId: String,
    val status: String,
)

data class CommunitySnapshot(
    val me: CommunityProfile,
    val myStats: CommunityStats,
)

    private val client = XenithSupabase.client


            this.email = email.trim()
            this.password = password
            }
    }

    suspend fun signIn(email: String, password: String) {
            this.email = email.trim()
            this.password = password
        }
    }


    suspend fun loadSnapshot(): CommunitySnapshot {
        val profiles = client.from("community_profiles").select().decodeList<CommunityProfile>()
        val stats = client.from("community_stats").select().decodeList<CommunityStats>()
        val statsById = stats.associateBy { it.userId }
                    else -> return@mapNotNull null
                }
    }

    suspend fun sendRequest(friendCode: String) {
    }

                put("p_request_id", requestId)
                put("p_accept", accept)
    }
}
