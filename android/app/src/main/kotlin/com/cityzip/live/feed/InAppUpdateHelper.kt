package com.cityzip.live.feed

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class PlayUpdateUiState(
    val updateDownloadedReadyToInstall: Boolean = false,
    val forcePlayUpdatePrompt: Boolean = false,
    val isDownloadingFlexible: Boolean = false,
)

/**
 * Policy-compliant Google Play In-App Updates controller (Flexible background downloads +
 * Immediate/Play prompt when required). Fails silently on sideloaded or debug builds.
 */
class InAppUpdateHelper(
    private val activity: Activity,
    private val launcher: ActivityResultLauncher<IntentSenderRequest>,
) {
    private val appUpdateManager: AppUpdateManager = AppUpdateManagerFactory.create(activity.applicationContext)
    private val _uiState = MutableStateFlow(PlayUpdateUiState())
    val uiState: StateFlow<PlayUpdateUiState> = _uiState.asStateFlow()

    private val installListener = InstallStateUpdatedListener { state ->
        when (state.installStatus()) {
            InstallStatus.DOWNLOADING, InstallStatus.PENDING -> {
                _uiState.value = _uiState.value.copy(isDownloadingFlexible = true)
            }
            InstallStatus.DOWNLOADED -> {
                _uiState.value = _uiState.value.copy(
                    isDownloadingFlexible = false,
                    updateDownloadedReadyToInstall = true,
                )
            }
            InstallStatus.INSTALLED, InstallStatus.CANCELED, InstallStatus.FAILED -> {
                _uiState.value = _uiState.value.copy(
                    isDownloadingFlexible = false,
                    updateDownloadedReadyToInstall = false,
                )
            }
            else -> Unit
        }
    }

    private var listenerRegistered = false

    fun checkForUpdate(minSupportedVersionCode: Int = 0) {
        if (!listenerRegistered) {
            appUpdateManager.registerListener(installListener)
            listenerRegistered = true
        }
        val currentVer = AppFeedManager.currentVersionCode(activity)
        val forceRequiredByServer = minSupportedVersionCode > 0 && currentVer in 1 until minSupportedVersionCode

        appUpdateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                handleUpdateInfo(info, forceRequiredByServer)
            }
            .addOnFailureListener { exc ->
                // Expected on sideloaded / debug installs without Play Store ownership
                Log.d("InAppUpdateHelper", "Play update check unavailable: ${exc.message}")
                if (forceRequiredByServer) {
                    _uiState.value = _uiState.value.copy(forcePlayUpdatePrompt = true)
                }
            }
    }

    fun onResume(minSupportedVersionCode: Int = 0) {
        val currentVer = AppFeedManager.currentVersionCode(activity)
        val forceRequiredByServer = minSupportedVersionCode > 0 && currentVer in 1 until minSupportedVersionCode

        appUpdateManager.appUpdateInfo
            .addOnSuccessListener { info ->
                if (info.installStatus() == InstallStatus.DOWNLOADED) {
                    _uiState.value = _uiState.value.copy(
                        isDownloadingFlexible = false,
                        updateDownloadedReadyToInstall = true,
                    )
                } else if (info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS) {
                    startFlow(info, AppUpdateType.IMMEDIATE)
                } else if (forceRequiredByServer && info.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE) {
                    handleUpdateInfo(info, forceRequiredByServer = true)
                }
            }
            .addOnFailureListener { /* no-op on non-Play installs */ }
    }

    private fun handleUpdateInfo(info: AppUpdateInfo, forceRequiredByServer: Boolean) {
        if (info.installStatus() == InstallStatus.DOWNLOADED) {
            _uiState.value = _uiState.value.copy(
                isDownloadingFlexible = false,
                updateDownloadedReadyToInstall = true,
            )
            return
        }
        if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) {
            if (forceRequiredByServer) {
                _uiState.value = _uiState.value.copy(forcePlayUpdatePrompt = true)
            }
            return
        }

        val immediateAllowed = info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE)
        val flexibleAllowed = info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)
        val highPriority = info.updatePriority() >= 4 || forceRequiredByServer

        when {
            highPriority && immediateAllowed -> startFlow(info, AppUpdateType.IMMEDIATE)
            flexibleAllowed -> startFlow(info, AppUpdateType.FLEXIBLE)
            immediateAllowed -> startFlow(info, AppUpdateType.IMMEDIATE)
            forceRequiredByServer -> _uiState.value = _uiState.value.copy(forcePlayUpdatePrompt = true)
        }
    }

    private fun startFlow(info: AppUpdateInfo, updateType: Int) {
        runCatching {
            appUpdateManager.startUpdateFlowForResult(
                info,
                launcher,
                AppUpdateOptions.newBuilder(updateType).build(),
            )
        }.onFailure { exc ->
            Log.w("InAppUpdateHelper", "Failed to start in-app update flow: ${exc.message}")
        }
    }

    fun completeFlexibleUpdate() {
        runCatching {
            appUpdateManager.completeUpdate()
        }
    }

    fun dismissDownloadedPrompt() {
        _uiState.value = _uiState.value.copy(updateDownloadedReadyToInstall = false)
    }

    fun dismissServerUpdatePrompt() {
        _uiState.value = _uiState.value.copy(forcePlayUpdatePrompt = false)
    }

    fun dispose() {
        if (listenerRegistered) {
            runCatching { appUpdateManager.unregisterListener(installListener) }
            listenerRegistered = false
        }
    }

    companion object {
        fun openPlayStoreListing(context: Context) {
            val pkg = context.packageName
            val openedMarket = runCatching {
                context.startActivity(
                    Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=$pkg")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
                true
            }.getOrDefault(false)
            if (!openedMarket) {
                runCatching {
                    context.startActivity(
                        Intent(
                            Intent.ACTION_VIEW,
                            Uri.parse("https://play.google.com/store/apps/details?id=$pkg"),
                        ).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) },
                    )
                }
            }
        }
    }
}
