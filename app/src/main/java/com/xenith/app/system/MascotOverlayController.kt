package com.xenith.app.system

import android.content.Context
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.WindowManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import com.xenith.app.AppDefaults
import com.xenith.app.ui.mascot.MascotOverlayScreen
import com.xenith.app.ui.mascot.MascotState
import com.xenith.app.ui.mascot.RememberRestEnterToIdle
import com.xenith.app.ui.theme.XenithTheme

/**
 * Manual Lifecycle + ViewModelStore + SavedStateRegistry owner attached to each fresh
 * [ComposeView] hosted inside a `TYPE_APPLICATION_OVERLAY` window.
 */
private class OverlayComposeOwner :
    LifecycleOwner,
    ViewModelStoreOwner,
    SavedStateRegistryOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val store = ViewModelStore()
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    fun onAttach() {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_START)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)
    }

    fun onDetach() {
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
        }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
        }
        if (lifecycleRegistry.currentState.isAtLeast(Lifecycle.State.CREATED)) {
            lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        }
        store.clear()
    }
}

/**
 * Displays the code-animated Xenith mascot overlay using `TYPE_APPLICATION_OVERLAY`.
 *
 * Always instantiates a fresh [ComposeView] on every [show] call (never reuses views across
 * remove/re-add), wires custom lifecycle/viewModel/savedState owners, drives lifecycle transitions
 * manually, and tears everything down cleanly on [dismiss].
 */
class MascotOverlayController(
    private val context: Context,
    private val onEmergencyOverrideConfirmed: () -> Unit = {},
    private val onOverlayDismissed: () -> Unit = {},
) {
    private val appContext = context.applicationContext
    private val windowManager = appContext.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val mainHandler = Handler(Looper.getMainLooper())

    private var activeView: ComposeView? = null
    private var activeOwner: OverlayComposeOwner? = null

    private var mascotState by mutableStateOf(MascotState.REST_ENTER)
    private var remainingMs by mutableLongStateOf(AppDefaults.restDurationMs)
    private var totalDurationMs by mutableLongStateOf(AppDefaults.restDurationMs)
    private var overrideHoldDurationMs by mutableLongStateOf(AppDefaults.overrideHoldDurationMs)

    val isShowing: Boolean
        get() = activeView != null

    fun show(
        initialState: MascotState,
        remainingMs: Long,
        totalDurationMs: Long,
        overrideHoldDurationMs: Long = AppDefaults.overrideHoldDurationMs,
    ): Boolean {
        if (!PermissionHelper.hasOverlayPermission(appContext)) return false

        runOnMain {
            // Always tear down any existing view so we never reuse a ComposeView across re-adds.
            dismissInternal(notifyCallback = false)

            this.mascotState = initialState
            this.remainingMs = remainingMs.coerceAtLeast(0L)
            this.totalDurationMs = totalDurationMs.coerceAtLeast(1L)
            this.overrideHoldDurationMs = overrideHoldDurationMs.coerceAtLeast(500L)

            val owner = OverlayComposeOwner()
            val composeView = ComposeView(appContext).apply {
                setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
                setViewTreeLifecycleOwner(owner)
                setViewTreeViewModelStoreOwner(owner)
                setViewTreeSavedStateRegistryOwner(owner)

                setContent {
                    RememberRestEnterToIdle(currentState = mascotState) {
                        if (mascotState == MascotState.REST_ENTER) {
                            mascotState = MascotState.REST_IDLE
                        }
                    }

                    XenithTheme(darkTheme = true) {
                        MascotOverlayScreen(
                            mascotState = mascotState,
                            remainingMs = this@MascotOverlayController.remainingMs,
                            totalDurationMs = this@MascotOverlayController.totalDurationMs,
                            overrideHoldDurationMs = this@MascotOverlayController.overrideHoldDurationMs,
                            onReturnHome = { sendUserHome() },
                            onOverrideHoldChanged = { holding ->
                                if (mascotState != MascotState.OVERRIDE_USED &&
                                    mascotState != MascotState.COMPLETE
                                ) {
                                    mascotState = if (holding) {
                                        MascotState.OVERRIDE_HOLD
                                    } else {
                                        MascotState.REST_IDLE
                                    }
                                }
                            },
                            onEmergencyOverrideCompleted = {
                                mascotState = MascotState.OVERRIDE_USED
                                onEmergencyOverrideConfirmed()
                                mainHandler.postDelayed({ dismiss() }, 1_100L)
                            },
                            onDismissComplete = { dismiss() },
                        )
                    }
                }
            }

            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                    WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
                PixelFormat.TRANSLUCENT,
            ).apply {
                gravity = Gravity.CENTER
            }

            try {
                owner.onAttach()
                windowManager.addView(composeView, params)
                activeOwner = owner
                activeView = composeView
            } catch (_: RuntimeException) {
                owner.onDetach()
                activeOwner = null
                activeView = null
            }
        }
        return true
    }

    fun updateTimer(remainingMs: Long, totalDurationMs: Long = this.totalDurationMs) {
        runOnMain {
            if (!isShowing) return@runOnMain
            this.remainingMs = remainingMs.coerceAtLeast(0L)
            this.totalDurationMs = totalDurationMs.coerceAtLeast(1L)
        }
    }

    fun updateState(newState: MascotState) {
        runOnMain {
            if (!isShowing) return@runOnMain
            this.mascotState = newState
        }
    }

    fun dismiss() {
        runOnMain {
            dismissInternal(notifyCallback = true)
        }
    }

    private fun dismissInternal(notifyCallback: Boolean) {
        val view = activeView
        val owner = activeOwner
        activeView = null
        activeOwner = null

        if (view != null) {
            try {
                windowManager.removeViewImmediate(view)
            } catch (_: IllegalArgumentException) {
                // View was already detached by the system.
            }
        }
        owner?.onDetach()

        if (notifyCallback && view != null) {
            onOverlayDismissed()
        }
    }

    private fun sendUserHome() {
        val homeIntent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        runCatching { appContext.startActivity(homeIntent) }
    }

    private fun runOnMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            mainHandler.post(block)
        }
    }
}
