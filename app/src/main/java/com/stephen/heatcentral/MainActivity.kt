package com.stephen.heatcentral

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import com.stephen.heatcentral.ui.HeatCentralScreen
import com.stephen.heatcentral.ui.HeatCentralSettingsScreen
import com.stephen.heatcentral.ui.HeatCentralViewModel
import com.stephen.heatcentral.widget.NbaScoreWidgetReceiver
import com.stephen.heatcentral.widget.NbaWidgetSyncWorker

class MainActivity : ComponentActivity() {
    private val viewModel: HeatCentralViewModel by viewModels()

    private var appWidgetId: Int = AppWidgetManager.INVALID_APPWIDGET_ID

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        appWidgetId = intent?.extras?.getInt(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID,
        ) ?: AppWidgetManager.INVALID_APPWIDGET_ID

        val isConfigureMode =
            (intent?.action == AppWidgetManager.ACTION_APPWIDGET_CONFIGURE) &&
                (appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID)

        if (isConfigureMode) {
            setResult(
                RESULT_CANCELED,
                Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
            )
        }

        val appWidgetManager = AppWidgetManager.getInstance(this)
        val canPinWidget = appWidgetManager.isRequestPinAppWidgetSupported
        val hasExistingWidget = appWidgetManager.getAppWidgetIds(
            ComponentName(this, NbaScoreWidgetReceiver::class.java),
        ).isNotEmpty()

        setContent {
            val uiState by viewModel.uiState.collectAsState()
            var showSettings by rememberSaveable { mutableStateOf(false) }
            BackHandler(enabled = showSettings && !isConfigureMode) {
                showSettings = false
            }

            if (showSettings && !isConfigureMode) {
                HeatCentralSettingsScreen(
                    uiState = uiState,
                    scheduleCutoffMinutesPht = uiState.scheduleCutoffMinutesPht,
                    onSelectThemePreset = viewModel::selectThemePreset,
                    onSelectGlassIntensity = viewModel::selectGlassIntensity,
                    onSelectScheduleCutoff = viewModel::selectScheduleCutoffMinutesPht,
                    onNotificationSettingChange = viewModel::setNotificationSetting,
                    onBack = { showSettings = false },
                )
            } else {
                HeatCentralScreen(
                    uiState = uiState,
                    isConfigureMode = isConfigureMode,
                    canPinWidget = canPinWidget,
                    hasExistingWidget = hasExistingWidget,
                    onSelectTeam = viewModel::selectTeam,
                    onSelectThemePreset = viewModel::selectThemePreset,
                    onSelectGlassIntensity = viewModel::selectGlassIntensity,
                    onKeepFinalAfterCutoffChange = viewModel::setKeepFinalAfterCutoff,
                    onRefresh = viewModel::refresh,
                    onSearchChange = viewModel::updateSearchQuery,
                    onConferenceChange = viewModel::updateConferenceFilter,
                    onPinWidget = { requestPinWidget(appWidgetManager) },
                    onDoneConfiguring = { finishWidgetConfiguration() },
                    onOpenSettings = { showSettings = true },
                )
            }
        }
    }

    private fun requestPinWidget(appWidgetManager: AppWidgetManager) {
        val provider = ComponentName(this, NbaScoreWidgetReceiver::class.java)
        if (appWidgetManager.getAppWidgetIds(provider).isNotEmpty()) {
            NbaWidgetSyncWorker.enqueueImmediateSync(this, forceRefresh = true)
            Toast.makeText(this, "Your COURTSIDE widget is being refreshed.", Toast.LENGTH_SHORT).show()
            return
        }
        if (appWidgetManager.isRequestPinAppWidgetSupported) {
            val requested = appWidgetManager.requestPinAppWidget(provider, null, null)
            if (!requested) {
                Toast.makeText(
                    this,
                    "Add COURTSIDE from your home screen widget picker.",
                    Toast.LENGTH_SHORT,
                ).show()
            }
        } else {
            Toast.makeText(
                this,
                "Long-press your home screen and choose Widgets → COURTSIDE.",
                Toast.LENGTH_LONG,
            ).show()
        }
    }

    private fun finishWidgetConfiguration() {
        val resultValue = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
        setResult(RESULT_OK, resultValue)
        finish()
    }
}
