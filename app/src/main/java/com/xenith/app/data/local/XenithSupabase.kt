package com.xenith.app.data.local

import com.xenith.app.BuildConfig
import io.github.jan.supabase.createSupabaseClient
import io.github.jan.supabase.auth.Auth
import io.github.jan.supabase.auth.FlowType
import io.github.jan.supabase.auth.handleDeeplinks
import io.github.jan.supabase.postgrest.Postgrest
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow

/** Shared client for the Xenith community backend. */
object XenithSupabase {
    private val _authCallbackEvents = MutableSharedFlow<Unit>(extraBufferCapacity = 1)
    val authCallbackEvents = _authCallbackEvents.asSharedFlow()
    const val AUTH_REDIRECT_URL = "xenith://auth-callback"

    val client = createSupabaseClient(
        supabaseUrl = BuildConfig.SUPABASE_URL,
        supabaseKey = BuildConfig.SUPABASE_PUBLISHABLE_KEY,
    ) {
        install(Auth) {
            flowType = FlowType.IMPLICIT
            scheme = "xenith"
            host = "auth-callback"
            defaultRedirectUrl = AUTH_REDIRECT_URL
        }
        install(Postgrest)
    }

    fun handleAuthDeepLink(intent: android.content.Intent) {
        client.handleDeeplinks(intent) { _authCallbackEvents.tryEmit(Unit) }
    }
}
