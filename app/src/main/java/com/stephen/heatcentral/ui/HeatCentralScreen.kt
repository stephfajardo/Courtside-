package com.stephen.heatcentral.ui

import android.Manifest
import android.app.TimePickerDialog
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.os.Build
import android.text.format.DateFormat
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.datastore.preferences.core.Preferences
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.stephen.heatcentral.widget.NotificationSettings
import com.stephen.heatcentral.widget.WidgetPreferences
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalInspectionMode
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Devices
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.stephen.heatcentral.R
import com.stephen.heatcentral.data.BestPerformer
import com.stephen.heatcentral.data.Conference
import com.stephen.heatcentral.data.GameState
import com.stephen.heatcentral.data.GlassIntensity
import com.stephen.heatcentral.data.NbaGame
import com.stephen.heatcentral.data.NbaTeam
import com.stephen.heatcentral.data.NbaTeams
import com.stephen.heatcentral.data.formatConferencePlace
import com.stephen.heatcentral.data.formatMatchTeamRecord
import com.stephen.heatcentral.data.PhtScheduleFormatter
import com.stephen.heatcentral.data.ResolvedWidgetPalette
import com.stephen.heatcentral.data.WidgetDisplayState
import com.stephen.heatcentral.data.WidgetThemePreset
import com.stephen.heatcentral.data.WidgetThemeResolver
import com.stephen.heatcentral.widget.TeamLogoCache
import java.time.Instant
import java.time.ZonedDateTime
import kotlin.math.pow

private val BebasNeue = FontFamily(Font(R.font.bebas_neue_regular))
private val BarlowCondensed = FontFamily(
    Font(R.font.barlow_condensed_medium, weight = FontWeight.Medium),
    Font(R.font.barlow_condensed_semibold, weight = FontWeight.SemiBold),
    Font(R.font.barlow_condensed_bold, weight = FontWeight.Bold),
)
private val Oswald = FontFamily(Font(R.font.oswald_var))
private val CourtsideTypography = Typography().let { base ->
    base.copy(
        displayLarge = base.displayLarge.copy(fontFamily = BebasNeue),
        displayMedium = base.displayMedium.copy(fontFamily = BebasNeue),
        displaySmall = base.displaySmall.copy(fontFamily = BebasNeue),
        headlineLarge = base.headlineLarge.copy(fontFamily = BebasNeue),
        headlineMedium = base.headlineMedium.copy(fontFamily = BebasNeue),
        headlineSmall = base.headlineSmall.copy(fontFamily = BebasNeue),
        titleLarge = base.titleLarge.copy(fontFamily = BarlowCondensed),
        titleMedium = base.titleMedium.copy(fontFamily = BarlowCondensed),
        titleSmall = base.titleSmall.copy(fontFamily = BarlowCondensed),
        labelLarge = base.labelLarge.copy(fontFamily = BarlowCondensed),
        labelMedium = base.labelMedium.copy(fontFamily = BarlowCondensed),
        labelSmall = base.labelSmall.copy(fontFamily = BarlowCondensed),
    )
}

private fun readableOn(background: Color): Color {
    fun channelLuminance(channel: Float): Float =
        if (channel <= 0.04045f) channel / 12.92f else ((channel + 0.055f) / 1.055f).pow(2.4f)

    val luminance = 0.2126f * channelLuminance(background.red) +
        0.7152f * channelLuminance(background.green) +
        0.0722f * channelLuminance(background.blue)
    return if (luminance > 0.179f) Color(0xFF080808) else Color.White
}

private fun parseColorHex(hex: String, fallback: Color): Color {
    return Color(WidgetThemeResolver.parseHexArgb(hex, fallback.value.toLong()))
}

@Composable
fun HeatCentralTheme(palette: ResolvedWidgetPalette, content: @Composable () -> Unit) {
    val primary = Color(palette.primaryColor)
    val bg = Color(palette.appBackground)
    val surface = Color(palette.backgroundMid)
    val textMain = Color(palette.textPrimary)
    val textMuted = Color(palette.textMuted)
    val border = Color(palette.glassBorderTop)

    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = primary,
            onPrimary = readableOn(primary),
            secondary = Color(palette.secondaryColor),
            background = bg,
            onBackground = textMain,
            surface = surface,
            onSurface = textMain,
            surfaceVariant = Color(palette.glassSurface),
            onSurfaceVariant = textMuted,
            outline = border,
        ),
        typography = CourtsideTypography,
        content = content,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeatCentralScreen(
    uiState: HeatCentralUiState,
    isConfigureMode: Boolean,
    canPinWidget: Boolean,
    hasExistingWidget: Boolean,
    onSelectTeam: (NbaTeam) -> Unit,
    onSelectThemePreset: (WidgetThemePreset) -> Unit,
    onSelectGlassIntensity: (GlassIntensity) -> Unit,
    onKeepFinalAfterCutoffChange: (Boolean) -> Unit,
    onRefresh: () -> Unit,
    onSearchChange: (String) -> Unit,
    onConferenceChange: (Conference?) -> Unit,
    onPinWidget: () -> Unit,
    onDoneConfiguring: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val palette = uiState.palette
    val appBg = Color(palette.appBackground)
    val accent = Color(palette.primaryColor)
    val actionAccent = accent.copy(
        red = accent.red * 0.82f,
        green = accent.green * 0.82f,
        blue = accent.blue * 0.82f,
    )
    val textMain = Color(palette.textPrimary)
    val textMuted = Color(palette.textMuted)

    HeatCentralTheme(palette = palette) {
        Scaffold(
            containerColor = appBg,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = appBg,
                        titleContentColor = textMain,
                    ),
                    title = {
                        Column {
                            Text(
                                text = "NBA COURTSIDE",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = BebasNeue,
                                    fontSize = 28.sp,
                                    fontWeight = FontWeight.Normal,
                                    letterSpacing = 1.5.sp,
                                ),
                            )
                            Text(
                                text = if (isConfigureMode) {
                                    "WIDGET SETUP • TEAM & STYLE"
                                } else {
                                    "SCORES • LIVE, FINAL & NEXT"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = textMuted,
                            )
                        }
                    },
                    actions = {
                        if (isConfigureMode) {
                            Button(
                                onClick = onDoneConfiguring,
                                colors = ButtonDefaults.buttonColors(
                                containerColor = accent,
                                contentColor = readableOn(accent),
                            ),
                                modifier = Modifier.padding(end = 8.dp),
                            ) {
                                Text("Save", fontWeight = FontWeight.Bold)
                            }
                        } else {
                            IconButton(onClick = onRefresh, enabled = !uiState.isRefreshing) {
                                if (uiState.isRefreshing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(20.dp),
                                        strokeWidth = 2.dp,
                                        color = Color(palette.accentHighlight),
                                    )
                                } else {
                                    Icon(
                                        painter = painterResource(R.drawable.ic_refresh),
                                        contentDescription = "Refresh scores",
                                        tint = textMain,
                                    )
                                }
                            }
                            IconButton(onClick = onOpenSettings) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_settings),
                                    contentDescription = "Settings",
                                    tint = textMain,
                                )
                            }
                        }
                    },
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                        .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "preview") {
                    WidgetPreviewCard(
                        state = uiState.widgetState,
                        palette = palette,
                        isRefreshing = uiState.isRefreshing,
                        onRefresh = onRefresh,
                    )
                }

                item(key = "actions") {
                    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                        val isWideLayout = maxWidth >= 480.dp
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
                        ) {
                            Button(
                                onClick = onPinWidget,
                                enabled = canPinWidget || hasExistingWidget,
                                modifier = if (isWideLayout) Modifier.width(320.dp) else Modifier.weight(1f),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = actionAccent,
                                    contentColor = readableOn(actionAccent),
                                ),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_add_widget),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = when {
                                        hasExistingWidget -> "Update Home Widget"
                                        canPinWidget -> "Add to Home"
                                        else -> "Use Widget Picker"
                                    },
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }

                            FilledTonalButton(
                                onClick = onRefresh,
                                enabled = !uiState.isRefreshing,
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color(palette.glassSurfaceStrong),
                                    contentColor = textMain,
                                ),
                            ) {
                                Icon(
                                    painter = painterResource(R.drawable.ic_refresh),
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Refresh", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                if (!isConfigureMode) {
                    item(key = "keep_final_score") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(palette.glassSurface))
                                .border(
                                    width = 1.dp,
                                    color = Color(palette.glassBorderTop),
                                    shape = RoundedCornerShape(14.dp),
                                )
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 10.dp),
                            ) {
                                Text(
                                    text = "Keep Final Score",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = textMain,
                                )
                                Text(
                                    text = "Keep the result after the selected time. A live game still replaces it at tip-off.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(palette.textSecondary),
                                )
                            }
                            Switch(
                                checked = uiState.keepFinalAfterCutoff,
                                onCheckedChange = onKeepFinalAfterCutoffChange,
                            )
                        }
                    }
                }

                if (isConfigureMode) {
                    item(key = "theme_picker") {
                        ThemeAndGlassSection(
                            selectedTeam = uiState.selectedTeam,
                            selectedPreset = uiState.themePreset,
                            selectedIntensity = uiState.glassIntensity,
                            palette = palette,
                            onSelectPreset = onSelectThemePreset,
                            onSelectIntensity = onSelectGlassIntensity,
                        )
                    }
                }

                item(key = "rule_banner") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color(palette.glassSurface))
                            .border(
                                width = 1.dp,
                                color = Color(palette.glassBorderTop),
                                shape = RoundedCornerShape(12.dp),
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            painter = painterResource(R.drawable.ic_schedule),
                            contentDescription = null,
                            tint = Color(palette.accentHighlight),
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = if (uiState.keepFinalAfterCutoff) {
                                "Live scores refresh during games • Final scores stay until the next game begins."
                            } else {
                                "Live scores refresh during games • The next matchup updates at your selected daily time."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(palette.textSecondary),
                        )
                    }
                }

                item(key = "team_header") {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = "Select NBA Team",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = textMain,
                            )
                            Text(
                                text = "${uiState.filteredTeams.size} teams",
                                style = MaterialTheme.typography.labelMedium,
                                color = textMuted,
                            )
                        }

                        OutlinedTextField(
                            value = uiState.searchQuery,
                            onValueChange = onSearchChange,
                            placeholder = { Text("Search team or city") },
                            leadingIcon = {
                                Icon(
                                    painter = painterResource(R.drawable.ic_search),
                                    contentDescription = null,
                                    tint = textMuted,
                                    modifier = Modifier.size(20.dp),
                                )
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = Color(palette.glassSurface),
                                unfocusedContainerColor = Color(palette.glassSurface),
                                focusedBorderColor = accent,
                                unfocusedBorderColor = Color(palette.glassBorderBottom),
                                focusedTextColor = textMain,
                                unfocusedTextColor = textMain,
                            ),
                            modifier = Modifier
                                .widthIn(max = 488.dp)
                                .fillMaxWidth()
                                .heightIn(min = 56.dp)
                                .align(Alignment.CenterHorizontally),
                        )

                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            ConferenceFilterChip(
                                label = "All (30)",
                                selected = uiState.conferenceFilter == null,
                                palette = palette,
                                onClick = { onConferenceChange(null) },
                            )
                            ConferenceFilterChip(
                                label = "Eastern",
                                selected = uiState.conferenceFilter == Conference.EAST,
                                palette = palette,
                                onClick = { onConferenceChange(Conference.EAST) },
                            )
                            ConferenceFilterChip(
                                label = "Western",
                                selected = uiState.conferenceFilter == Conference.WEST,
                                palette = palette,
                                onClick = { onConferenceChange(Conference.WEST) },
                            )
                        }
                    }
                }

                items(items = uiState.filteredTeams, key = { it.id }) { team ->
                    TeamRow(
                        team = team,
                        selected = team.id == uiState.selectedTeam.id,
                        palette = palette,
                        onClick = { onSelectTeam(team) },
                    )
                }

                    item(key = "bottom_spacer") {
                        Spacer(modifier = Modifier.height(16.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HeatCentralSettingsScreen(
    uiState: HeatCentralUiState,
    scheduleCutoffMinutesPht: Int,
    onSelectThemePreset: (WidgetThemePreset) -> Unit,
    onSelectGlassIntensity: (GlassIntensity) -> Unit,
    onSelectScheduleCutoff: (Int) -> Unit,
    onNotificationSettingChange: (Preferences.Key<Boolean>, Boolean) -> Unit,
    onBack: () -> Unit,
) {
    val palette = uiState.palette
    val appBg = Color(palette.appBackground)
    val textMain = Color(palette.textPrimary)
    val textMuted = Color(palette.textMuted)
    val context = LocalContext.current

    HeatCentralTheme(palette = palette) {
        Scaffold(
            containerColor = appBg,
            topBar = {
                TopAppBar(
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                painter = painterResource(R.drawable.ic_arrow_back),
                                contentDescription = "Back",
                                tint = textMain,
                            )
                        }
                    },
                    title = {
                        Column {
                            Text(
                                text = "SETTINGS",
                                style = MaterialTheme.typography.headlineSmall.copy(
                                    fontFamily = BebasNeue,
                                    letterSpacing = 1.5.sp,
                                ),
                            )
                            Text(
                                text = "WIDGET APPEARANCE & UPDATES",
                                style = MaterialTheme.typography.labelSmall,
                                color = textMuted,
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = appBg,
                        titleContentColor = textMain,
                    ),
                )
            },
        ) { innerPadding ->
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.TopCenter,
            ) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 720.dp)
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "widget_look") {
                        ThemeAndGlassSection(
                            selectedTeam = uiState.selectedTeam,
                            selectedPreset = uiState.themePreset,
                            selectedIntensity = uiState.glassIntensity,
                            palette = palette,
                            onSelectPreset = onSelectThemePreset,
                            onSelectIntensity = onSelectGlassIntensity,
                        )
                    }

                    item(key = "game_notifications") {
                        GameNotificationsSection(
                            selectedTeam = uiState.selectedTeam,
                            notificationSettings = uiState.notificationSettings,
                            palette = palette,
                            onNotificationSettingChange = onNotificationSettingChange,
                        )
                    }

                    item(key = "schedule_cutoff") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(palette.glassSurface))
                                .border(1.dp, Color(palette.glassBorderTop), RoundedCornerShape(18.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "Daily Schedule Update",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = textMain,
                            )
                            Text(
                                text = "Choose when the widget switches to the next matchup. Until then, a finished game stays visible with a preview of the next game.",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(palette.textSecondary),
                            )
                            FilledTonalButton(
                                onClick = {
                                    TimePickerDialog(
                                        context,
                                        { _, hourOfDay, minute ->
                                            onSelectScheduleCutoff(hourOfDay * 60 + minute)
                                        },
                                        scheduleCutoffMinutesPht / 60,
                                        scheduleCutoffMinutesPht % 60,
                                        DateFormat.is24HourFormat(context),
                                    ).show()
                                },
                                colors = ButtonDefaults.filledTonalButtonColors(
                                    containerColor = Color(palette.glassSurfaceStrong),
                                    contentColor = textMain,
                                ),
                            ) {
                                Text(
                                    text = "${PhtScheduleFormatter.formatScheduleCutoffTimePht(scheduleCutoffMinutesPht)}  •  Change",
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                            Text(
                                text = "Android may delay background updates while offline or in power-saving mode.",
                                style = MaterialTheme.typography.labelSmall,
                                color = textMuted,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GameNotificationsSection(
    selectedTeam: NbaTeam,
    notificationSettings: NotificationSettings,
    palette: ResolvedWidgetPalette,
    onNotificationSettingChange: (Preferences.Key<Boolean>, Boolean) -> Unit,
) {
    val context = LocalContext.current
    val textMain = Color(palette.textPrimary)
    val textMuted = Color(palette.textMuted)

    var hasNotificationPermission by remember {
        mutableStateOf(
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS,
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasNotificationPermission = granted
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(palette.glassSurface))
            .border(1.dp, Color(palette.glassBorderTop), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Game Notifications",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = textMain,
        )
        Text(
            text = "Get live alerts for ${selectedTeam.abbreviation} games in Philippine time. Tapping any notification opens the app.",
            style = MaterialTheme.typography.bodySmall,
            color = Color(palette.textSecondary),
        )

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasNotificationPermission) {
            FilledTonalButton(
                onClick = {
                    permissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                },
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = Color(palette.accentHighlight).copy(alpha = 0.3f),
                    contentColor = textMain,
                ),
            ) {
                Text(text = "Grant Notification Permission", fontWeight = FontWeight.SemiBold)
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        val items = listOf(
            Triple("Game starting", notificationSettings.gameStarting, WidgetPreferences.KEY_NOTIF_GAME_STARTING),
            Triple("Halftime", notificationSettings.halftime, WidgetPreferences.KEY_NOTIF_HALFTIME),
            Triple("About 3 mins left in halftime (estimate)", notificationSettings.halftime3Min, WidgetPreferences.KEY_NOTIF_HALFTIME_3MIN),
            Triple("About 2 mins left in halftime (estimate)", notificationSettings.halftime2Min, WidgetPreferences.KEY_NOTIF_HALFTIME_2MIN),
            Triple("About 1 min left in halftime (estimate)", notificationSettings.halftime1Min, WidgetPreferences.KEY_NOTIF_HALFTIME_1MIN),
            Triple("2nd quarter starting", notificationSettings.q2Starting, WidgetPreferences.KEY_NOTIF_Q2_STARTING),
            Triple("3rd quarter starting", notificationSettings.q3Starting, WidgetPreferences.KEY_NOTIF_Q3_STARTING),
            Triple("4th quarter starting", notificationSettings.q4Starting, WidgetPreferences.KEY_NOTIF_Q4_STARTING),
            Triple("Overtime", notificationSettings.overtime, WidgetPreferences.KEY_NOTIF_OVERTIME),
            Triple("Close game (5 points or less late in 4th)", notificationSettings.closeGame, WidgetPreferences.KEY_NOTIF_CLOSE_GAME),
            Triple("Final score", notificationSettings.finalScore, WidgetPreferences.KEY_NOTIF_FINAL_SCORE),
        )

        for ((label, checked, key) in items) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.bodyMedium,
                    color = textMain,
                    modifier = Modifier.weight(1f),
                )
                Switch(
                    checked = checked,
                    onCheckedChange = { enabled ->
                        onNotificationSettingChange(key, enabled)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color(palette.accentHighlight),
                        checkedTrackColor = Color(palette.accentHighlight).copy(alpha = 0.5f),
                    ),
                )
            }
        }
    }
}

@Composable
private fun ThemeAndGlassSection(
    selectedTeam: NbaTeam,
    selectedPreset: WidgetThemePreset,
    selectedIntensity: GlassIntensity,
    palette: ResolvedWidgetPalette,
    onSelectPreset: (WidgetThemePreset) -> Unit,
    onSelectIntensity: (GlassIntensity) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(Color(palette.glassSurface))
            .border(1.dp, Color(palette.glassBorderTop), RoundedCornerShape(18.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(
            text = "Widget Look",
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.Bold,
            color = Color(palette.textPrimary),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            for (preset in WidgetThemePreset.entries) {
                val swatchPrimary = Color(
                    WidgetThemeResolver.parseHexArgb(
                        preset.previewPrimaryHex ?: selectedTeam.primaryColorHex,
                        palette.primaryColor,
                    )
                )
                val swatchSecondary = Color(
                    WidgetThemeResolver.parseHexArgb(
                        preset.previewSecondaryHex ?: selectedTeam.secondaryColorHex,
                        palette.secondaryColor,
                    )
                )
                val isSelected = preset == selectedPreset

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (isSelected) Color(palette.glassSurfaceStrong) else Color.Transparent
                        )
                        .border(
                            width = if (isSelected) 1.5.dp else 1.dp,
                            color = if (isSelected) Color(palette.accentHighlight) else Color(palette.glassBorderBottom),
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelectPreset(preset) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(width = 44.dp, height = 22.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                Brush.linearGradient(listOf(swatchPrimary, swatchSecondary))
                            )
                            .semantics { contentDescription = "${preset.displayName} color preview" },
                    )
                    Spacer(modifier = Modifier.height(5.dp))
                    Text(
                        text = preset.displayName,
                        fontSize = 11.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) Color(palette.textPrimary) else Color(palette.textSecondary),
                        maxLines = 1,
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "Surface:",
                style = MaterialTheme.typography.labelMedium,
                color = Color(palette.textMuted),
            )
            for (intensity in GlassIntensity.entries) {
                val active = intensity == selectedIntensity
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (active) Color(palette.accentHighlight).copy(alpha = 0.24f) else Color(palette.glassSurface)
                        )
                        .border(
                            width = if (active) 1.dp else 0.5.dp,
                            color = if (active) Color(palette.accentHighlight) else Color(palette.glassBorderBottom),
                            shape = RoundedCornerShape(10.dp),
                        )
                        .clickable { onSelectIntensity(intensity) }
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = intensity.displayName,
                        fontSize = 12.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        color = if (active) Color(palette.textPrimary) else Color(palette.textMuted),
                    )
                }
            }
        }
    }
}

@Composable
private fun ConferenceFilterChip(
    label: String,
    selected: Boolean,
    palette: ResolvedWidgetPalette,
    onClick: () -> Unit,
) {
    val accent = Color(palette.primaryColor)
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = accent.copy(alpha = 0.34f),
            selectedLabelColor = Color(palette.textPrimary),
            containerColor = Color(palette.glassSurface),
            labelColor = Color(palette.textMuted),
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            borderColor = Color(palette.glassBorderBottom),
            selectedBorderColor = Color(palette.accentHighlight),
        ),
    )
}

@Composable
private fun WidgetPreviewCard(
    state: WidgetDisplayState,
    palette: ResolvedWidgetPalette,
    isRefreshing: Boolean,
    onRefresh: () -> Unit,
) {
    val shape = RoundedCornerShape(24.dp)

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                Brush.linearGradient(
                    colors = listOf(
                        Color(palette.backgroundStart),
                        Color(palette.backgroundMid),
                        Color(palette.backgroundEnd),
                    ),
                ),
            )
            .drawBehind {
                // Soft ambient radial glow orbs matching widget GlassBackgroundRenderer
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(palette.glowPrimary), Color.Transparent),
                        center = Offset(size.width * 0.14f, size.height * 0.16f),
                        radius = size.maxDimension * 0.65f,
                    ),
                    radius = size.maxDimension * 0.65f,
                    center = Offset(size.width * 0.14f, size.height * 0.16f),
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(Color(palette.glowSecondary), Color.Transparent),
                        center = Offset(size.width * 0.90f, size.height * 0.86f),
                        radius = size.maxDimension * 0.60f,
                    ),
                    radius = size.maxDimension * 0.60f,
                    center = Offset(size.width * 0.90f, size.height * 0.86f),
                )
                // Diagonal glass highlight sheen
                drawRect(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(palette.glassHighlight),
                            Color.Transparent,
                        ),
                        start = Offset.Zero,
                        end = Offset(size.width * 0.72f, size.height * 0.68f),
                    ),
                )
            }
            .border(
                width = 1.2.dp,
                brush = Brush.linearGradient(
                    colors = listOf(
                        Color(palette.glassBorderTop),
                        Color(palette.glassBorderBottom),
                    ),
                ),
                shape = shape,
            )
            .padding(16.dp),
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                PreviewStatusPills(state = state, palette = palette)
                Text(
                    text = "LIVE WIDGET PREVIEW",
                    style = MaterialTheme.typography.labelSmall.copy(
                        letterSpacing = 0.9.sp,
                        fontWeight = FontWeight.SemiBold,
                    ),
                    color = Color(palette.textMuted),
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (state) {
                is WidgetDisplayState.LiveGame -> {
                    PreviewLiveContent(state.team, state.game, state.updatedAt, palette)
                }

                is WidgetDisplayState.RecentFinalGame -> {
                    PreviewRecentFinalContent(state, palette)
                }

                is WidgetDisplayState.NextScheduledGame -> {
                    PreviewNextGameContent(state.team, state.game, state.updatedAt, palette)
                }

                is WidgetDisplayState.PostponedGame -> {
                    PreviewPostponedContent(state, palette)
                }

                is WidgetDisplayState.NoUpcomingGame -> {
                    PreviewMessageContent(
                        team = state.team,
                        palette = palette,
                        title = "No Upcoming Game",
                        subtitle = "No upcoming matchup at the selected cutoff.",
                        meta = "Checked ${PhtScheduleFormatter.formatUpdatedAtPht(state.updatedAt)}",
                    )
                }

                is WidgetDisplayState.Error -> {
                    PreviewMessageContent(
                        team = state.team,
                        palette = palette,
                        title = "Couldn't Load NBA Feed",
                        subtitle = state.message,
                        meta = "Tap refresh to try again",
                        onClickMeta = onRefresh,
                    )
                }

                is WidgetDisplayState.Loading -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        NbaTeamLogo(
                            teamId = state.team.id,
                            abbreviation = state.team.abbreviation,
                            logoUrl = state.team.logoUrl,
                            colorHex = state.team.primaryColorHex,
                            palette = palette,
                            sizeDp = 44,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = state.team.fullName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = Color(palette.textPrimary),
                            )
                            Text(
                                text = if (isRefreshing) {
                                    "Checking live scores, final recap & logos…"
                                } else {
                                    "Ready to sync"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(palette.textSecondary),
                            )
                        }
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(20.dp),
                                strokeWidth = 2.dp,
                                color = Color(palette.accentHighlight),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PreviewStatusPills(state: WidgetDisplayState, palette: ResolvedWidgetPalette) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        when (state) {
            is WidgetDisplayState.LiveGame -> {
                PreviewPill(
                    label = "● LIVE • ${PhtScheduleFormatter.formatLiveStatus(state.game)}",
                    bg = Color(palette.liveBadgeBg),
                    fg = readableOn(Color(palette.liveBadgeBg)),
                )
            }

            is WidgetDisplayState.RecentFinalGame -> {
                PreviewPill(
                    label = PhtScheduleFormatter.formatFinalLabel(state.game),
                    bg = Color(palette.glassSurfaceStrong),
                    fg = Color(palette.textPrimary),
                )
                if (state.isWin != null) {
                    PreviewPill(
                        label = if (state.isWin) "WIN" else "LOSS",
                        bg = Color(if (state.isWin) palette.winBadgeBg else palette.lossBadgeBg),
                        fg = readableOn(Color(if (state.isWin) palette.winBadgeBg else palette.lossBadgeBg)),
                    )
                }
            }

            is WidgetDisplayState.NextScheduledGame -> {
                PreviewPill(
                    label = "NEXT GAME",
                    bg = Color(palette.nextBadgeBg),
                    fg = Color.White,
                )
            }

            is WidgetDisplayState.PostponedGame -> {
                PreviewPill(
                    label = "POSTPONED",
                    bg = Color(palette.postponedBadgeBg),
                    fg = Color(palette.postponedBadgeText),
                )
            }

            is WidgetDisplayState.NoUpcomingGame -> {
                PreviewPill(
                    label = "NO GAME",
                    bg = Color(palette.glassSurfaceStrong),
                    fg = Color(palette.textSecondary),
                )
            }

            is WidgetDisplayState.Error -> {
                PreviewPill(
                    label = "OFFLINE",
                    bg = Color(palette.postponedBadgeBg),
                    fg = Color(palette.postponedBadgeText),
                )
            }

            is WidgetDisplayState.Loading -> {
                PreviewPill(
                    label = "SYNCING",
                    bg = Color(palette.glassSurfaceStrong),
                    fg = Color(palette.textSecondary),
                )
            }
        }
    }
}

@Composable
private fun PreviewPill(label: String, bg: Color, fg: Color) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(bg)
            .padding(horizontal = 9.dp, vertical = 4.dp),
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.Bold,
            color = fg,
            maxLines = 1,
        )
    }
}

@Composable
private fun PreviewLiveContent(
    team: NbaTeam,
    game: NbaGame,
    updatedAt: Instant,
    palette: ResolvedWidgetPalette,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PreviewQuarterScoreTable(game = game, selectedTeamId = team.id, palette = palette)
        val footer = buildString {
            if (game.venue.isNotBlank()) {
                append(game.venue)
                append(" • ")
            }
            if (game.broadcast.isNotBlank()) {
                append(game.broadcast)
                append(" • ")
            }
            append("Auto-updated ")
            append(PhtScheduleFormatter.formatUpdatedAtPht(updatedAt))
        }
        Text(
            text = footer,
            style = MaterialTheme.typography.labelSmall,
            color = Color(palette.textMuted),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun PreviewQuarterScoreTable(
    game: NbaGame,
    selectedTeamId: String,
    palette: ResolvedWidgetPalette,
) {
    val quarterCount = maxOf(4, game.homeQuarterScores.size, game.awayQuarterScores.size)
    val teamColumnWidth = 112.dp
    val totalColumnWidth = 38.dp

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Color(palette.glassSurface))
            .padding(horizontal = 8.dp, vertical = 6.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "TEAM",
                modifier = Modifier.width(teamColumnWidth),
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color(palette.textMuted),
            )
            repeat(quarterCount) { index ->
                Text(
                    text = if (index < 4) "${index + 1}" else "OT${index - 3}",
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(palette.textMuted),
                )
            }
            Text(
                text = "T",
                modifier = Modifier.width(totalColumnWidth),
                textAlign = TextAlign.End,
                fontSize = 10.sp,
                fontWeight = FontWeight.Bold,
                color = Color(palette.textMuted),
            )
        }

        PreviewQuarterTeamRow(
            teamId = game.awayTeamId,
            abbreviation = game.awayAbbreviation,
            name = game.awayName,
            record = formatMatchTeamRecord(game.awayRecord),
            conferencePlace = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
            logoUrl = game.awayLogoUrl,
            colorHex = game.awayColorHex,
            quarterScores = game.awayQuarterScores,
            total = game.awayScore,
            selected = game.awayTeamId == selectedTeamId,
            quarterCount = quarterCount,
            teamColumnWidth = teamColumnWidth,
            totalColumnWidth = totalColumnWidth,
            palette = palette,
        )
        PreviewQuarterTeamRow(
            teamId = game.homeTeamId,
            abbreviation = game.homeAbbreviation,
            name = game.homeName,
            record = formatMatchTeamRecord(game.homeRecord),
            conferencePlace = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
            logoUrl = game.homeLogoUrl,
            colorHex = game.homeColorHex,
            quarterScores = game.homeQuarterScores,
            total = game.homeScore,
            selected = game.homeTeamId == selectedTeamId,
            quarterCount = quarterCount,
            teamColumnWidth = teamColumnWidth,
            totalColumnWidth = totalColumnWidth,
            palette = palette,
        )
    }
}

@Composable
private fun PreviewQuarterTeamRow(
    teamId: String,
    abbreviation: String,
    name: String,
    record: String,
    conferencePlace: String,
    logoUrl: String,
    colorHex: String,
    quarterScores: List<String>,
    total: String,
    selected: Boolean,
    quarterCount: Int,
    teamColumnWidth: androidx.compose.ui.unit.Dp,
    totalColumnWidth: androidx.compose.ui.unit.Dp,
    palette: ResolvedWidgetPalette,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.width(teamColumnWidth)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                NbaTeamLogo(
                    teamId = teamId,
                    abbreviation = abbreviation,
                    logoUrl = logoUrl,
                    colorHex = colorHex,
                    palette = palette,
                    sizeDp = 28,
                )
                Spacer(modifier = Modifier.width(5.dp))
                Text(
                    text = name,
                    modifier = Modifier.weight(1f),
                    fontSize = 11.sp,
                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                    color = Color(if (selected) palette.textPrimary else palette.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Text(
                text = record,
                fontSize = 9.sp,
                lineHeight = 9.sp,
                color = Color(palette.textMuted),
                maxLines = 1,
            )
            Text(
                text = conferencePlace,
                fontSize = 9.sp,
                lineHeight = 9.sp,
                color = Color(palette.textMuted),
                maxLines = 1,
            )
        }
        repeat(quarterCount) { index ->
            Text(
                text = quarterScores.getOrNull(index).orEmpty().ifBlank { "-" },
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 10.sp,
                color = Color(palette.textSecondary),
                maxLines = 1,
            )
        }
        Text(
            text = total.ifBlank { "-" },
            modifier = Modifier.width(totalColumnWidth),
            textAlign = TextAlign.End,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            color = Color(palette.textPrimary),
            maxLines = 1,
        )
    }
}

@Composable
private fun PreviewRecentFinalContent(
    state: WidgetDisplayState.RecentFinalGame,
    palette: ResolvedWidgetPalette,
) {
    val game = state.game
    val awayNum = game.awayScore.toIntOrNull()
    val homeNum = game.homeScore.toIntOrNull()
    val awayWon = awayNum != null && homeNum != null && awayNum > homeNum
    val homeWon = awayNum != null && homeNum != null && homeNum > awayNum

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        // Frosted scoreboard strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(Color(palette.glassSurface))
                .border(1.dp, Color(palette.glassBorderBottom), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.weight(1f),
            ) {
                NbaTeamLogo(
                    teamId = game.awayTeamId,
                    abbreviation = game.awayAbbreviation,
                    logoUrl = game.awayLogoUrl,
                    colorHex = game.awayColorHex,
                    palette = palette,
                    sizeDp = 40,
                )
                Spacer(modifier = Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = game.awayName,
                        fontSize = 13.sp,
                        fontWeight = if (awayWon) FontWeight.Bold else FontWeight.Medium,
                        color = Color(if (game.awayTeamId == state.team.id) palette.textPrimary else palette.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatMatchTeamRecord(game.awayRecord),
                        fontSize = 10.sp,
                        color = Color(palette.textMuted),
                        maxLines = 1,
                    )
                    Text(
                        text = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
                        fontSize = 10.sp,
                        color = Color(palette.textMuted),
                        maxLines = 1,
                    )
                    Text(
                        text = game.awayScore.ifBlank { "-" },
                        fontFamily = Oswald,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(if (awayWon) palette.accentHighlight else palette.textPrimary),
                    )
                }
            }

            Text(
                text = "–",
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
                color = Color(palette.textMuted),
                modifier = Modifier.padding(horizontal = 6.dp),
            )

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.weight(1f),
            ) {
                Column(
                    modifier = Modifier.weight(1f),
                    horizontalAlignment = Alignment.End,
                ) {
                    Text(
                        text = game.homeName,
                        fontSize = 13.sp,
                        fontWeight = if (homeWon) FontWeight.Bold else FontWeight.Medium,
                        color = Color(if (game.homeTeamId == state.team.id) palette.textPrimary else palette.textSecondary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = formatMatchTeamRecord(game.homeRecord),
                        fontSize = 10.sp,
                        color = Color(palette.textMuted),
                        maxLines = 1,
                    )
                    Text(
                        text = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
                        fontSize = 10.sp,
                        color = Color(palette.textMuted),
                        maxLines = 1,
                    )
                    Text(
                        text = game.homeScore.ifBlank { "-" },
                        fontFamily = Oswald,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Color(if (homeWon) palette.accentHighlight else palette.textPrimary),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                NbaTeamLogo(
                    teamId = game.homeTeamId,
                    abbreviation = game.homeAbbreviation,
                    logoUrl = game.homeLogoUrl,
                    colorHex = game.homeColorHex,
                    palette = palette,
                    sizeDp = 40,
                )
            }
        }

        // Dedicated Best Performer section
        val performer = state.bestPerformer
        if (performer != null) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color(palette.glassSurfaceStrong))
                    .border(1.dp, Color(palette.glassBorderTop), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "★ BEST PERFORMER",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.8.sp,
                            color = Color(palette.accentHighlight),
                        )
                        Text(
                            text = performer.name,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(palette.textPrimary),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    PreviewPill(
                        label = performer.teamAbbreviation,
                        bg = Color(palette.glassSurface),
                        fg = Color(palette.textPrimary),
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    StatChip(label = "PTS", value = performer.points.toString(), palette = palette, modifier = Modifier.weight(1f))
                    StatChip(label = "REB", value = performer.rebounds.toString(), palette = palette, modifier = Modifier.weight(1f))
                    StatChip(label = "AST", value = performer.assists.toString(), palette = palette, modifier = Modifier.weight(1f))
                }

                val extras = performer.notableExtras(maxCount = 3)
                if (extras.isNotEmpty()) {
                    Text(
                        text = extras.joinToString("   •   "),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(palette.textSecondary),
                        maxLines = 1,
                    )
                }
            }
        }

        // Next scheduled game after the selected cutoff
        val next = state.nextGame
        if (next != null) {
            val now = Instant.now()
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(palette.nextBadgeBg))
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "NEXT ${next.opponentPrefix(state.team.id)} ${next.opponentAbbreviation(state.team.id)}  •  ${PhtScheduleFormatter.formatGameTimePht(next.startTime, now)}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun StatChip(
    label: String,
    value: String,
    palette: ResolvedWidgetPalette,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(Color(palette.glassSurface))
            .padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            text = value,
            fontFamily = Oswald,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = Color(palette.textPrimary),
        )
        Text(
            text = label,
            fontSize = 9.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color(palette.textMuted),
        )
    }
}

@Composable
private fun PreviewNextGameContent(
    team: NbaTeam,
    game: NbaGame,
    updatedAt: Instant,
    palette: ResolvedWidgetPalette,
) {
    val now = Instant.now()
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                NbaTeamLogo(game.awayTeamId, game.awayAbbreviation, game.awayLogoUrl, game.awayColorHex, palette, 48)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = game.awayName,
                    fontWeight = if (game.awayTeamId == team.id) FontWeight.Bold else FontWeight.Medium,
                    color = Color(if (game.awayTeamId == team.id) palette.textPrimary else palette.textSecondary),
                    fontSize = 13.sp,
                    maxLines = 1,
                )
                Text(
                    text = formatMatchTeamRecord(game.awayRecord),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
                Text(
                    text = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
            }
            Text(
                text = "@",
                fontWeight = FontWeight.Bold,
                color = Color(palette.textMuted),
                fontSize = 16.sp,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.weight(1f)) {
                NbaTeamLogo(game.homeTeamId, game.homeAbbreviation, game.homeLogoUrl, game.homeColorHex, palette, 48)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = game.homeName,
                    fontWeight = if (game.homeTeamId == team.id) FontWeight.Bold else FontWeight.Medium,
                    color = Color(if (game.homeTeamId == team.id) palette.textPrimary else palette.textSecondary),
                    fontSize = 13.sp,
                    maxLines = 1,
                )
                Text(
                    text = formatMatchTeamRecord(game.homeRecord),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
                Text(
                    text = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(palette.glassSurfaceStrong))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = PhtScheduleFormatter.formatGameTimePht(game.startTime, now),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color(palette.textPrimary),
                textAlign = TextAlign.Center,
            )
            Spacer(modifier = Modifier.height(3.dp))
            val extra = buildString {
                append(PhtScheduleFormatter.formatCountdown(game.startTime, now))
                if (game.venue.isNotBlank()) {
                    append(" • ")
                    append(game.venue)
                }
            }
            Text(
                text = extra,
                style = MaterialTheme.typography.labelSmall,
                color = Color(palette.accentHighlight),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Updated ${PhtScheduleFormatter.formatUpdatedAtPht(updatedAt)}",
            style = MaterialTheme.typography.labelSmall,
            color = Color(palette.textMuted),
        )
    }
}

@Composable
private fun PreviewPostponedContent(
    state: WidgetDisplayState.PostponedGame,
    palette: ResolvedWidgetPalette,
) {
    val game = state.game
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(palette.glassSurface))
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NbaTeamLogo(game.awayTeamId, game.awayAbbreviation, game.awayLogoUrl, game.awayColorHex, palette, 38)
            Spacer(modifier = Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = game.awayName,
                    fontWeight = FontWeight.Bold,
                    color = Color(palette.textPrimary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatMatchTeamRecord(game.awayRecord),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
                Text(
                    text = formatConferencePlace(game.awayTeamId, game.awayConferencePlace),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
                Text(
                    text = game.homeName,
                    color = Color(palette.textSecondary),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = formatMatchTeamRecord(game.homeRecord),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
                Text(
                    text = formatConferencePlace(game.homeTeamId, game.homeConferencePlace),
                    fontSize = 10.sp,
                    color = Color(palette.textMuted),
                    maxLines = 1,
                )
                Text(
                    text = game.statusText.ifBlank { "This matchup has been postponed." },
                    style = MaterialTheme.typography.bodySmall,
                    color = Color(palette.postponedBadgeText),
                )
            }
            NbaTeamLogo(game.homeTeamId, game.homeAbbreviation, game.homeLogoUrl, game.homeColorHex, palette, 38)
        }
        val next = state.nextGame
        if (next != null) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(palette.nextBadgeBg))
                    .padding(8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "NEXT ${next.opponentPrefix(state.team.id)} ${next.opponentAbbreviation(state.team.id)} • ${PhtScheduleFormatter.formatGameTimePht(next.startTime, Instant.now())}",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(palette.nextBadgeText),
                )
            }
        }
    }
}

@Composable
private fun PreviewMessageContent(
    team: NbaTeam,
    palette: ResolvedWidgetPalette,
    title: String,
    subtitle: String,
    meta: String,
    onClickMeta: (() -> Unit)? = null,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        NbaTeamLogo(team.id, team.abbreviation, team.logoUrl, team.primaryColorHex, palette, 46)
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = Color(palette.textPrimary),
            )
            Text(text = subtitle, style = MaterialTheme.typography.bodySmall, color = Color(palette.textSecondary))
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = meta,
                style = MaterialTheme.typography.labelSmall,
                color = Color(palette.accentHighlight),
                modifier = if (onClickMeta != null) Modifier.clickable(onClick = onClickMeta) else Modifier,
            )
        }
    }
}

@Composable
private fun TeamRow(
    team: NbaTeam,
    selected: Boolean,
    palette: ResolvedWidgetPalette,
    onClick: () -> Unit,
) {
    val teamPrimary = parseColorHex(team.primaryColorHex, Color(palette.primaryColor))
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = if (selected) teamPrimary.copy(alpha = 0.22f) else Color(palette.glassSurface),
        modifier = Modifier
            .fillMaxWidth()
            .border(
                width = if (selected) 1.5.dp else 1.dp,
                color = if (selected) Color(palette.accentHighlight) else Color(palette.glassBorderBottom),
                shape = RoundedCornerShape(14.dp),
            )
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            NbaTeamLogo(
                teamId = team.id,
                abbreviation = team.abbreviation,
                logoUrl = team.logoUrl,
                colorHex = team.primaryColorHex,
                palette = palette,
                sizeDp = 38,
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = team.fullName,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color(palette.textPrimary),
                )
                Text(
                    text = "${team.conference.label} Conference",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(palette.textMuted),
                )
            }
            if (selected) {
                Box(
                    modifier = Modifier
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(Color(palette.primaryColor)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painter = painterResource(R.drawable.ic_check),
                        contentDescription = "Selected",
                        tint = Color(palette.textPrimary),
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun NbaTeamLogo(
    teamId: String,
    abbreviation: String,
    logoUrl: String,
    colorHex: String,
    palette: ResolvedWidgetPalette,
    sizeDp: Int,
) {
    val isPreview = LocalInspectionMode.current
    val context = LocalContext.current
    val logoBitmap by produceState<Bitmap?>(initialValue = null, teamId, logoUrl, sizeDp, isPreview) {
        if (!isPreview) {
            value = TeamLogoCache.loadLogoBitmap(
                context = context,
                teamId = teamId,
                logoUrl = logoUrl,
                targetSizeDp = sizeDp.coerceAtLeast(40),
                distinctImageCount = 3,
                allowNetworkDownload = true,
            )
        }
    }

    if (logoBitmap != null) {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape((sizeDp / 4).dp))
                .background(Color(palette.glassSurfaceStrong))
                .padding(4.dp),
            contentAlignment = Alignment.Center,
        ) {
            Image(
                bitmap = logoBitmap!!.asImageBitmap(),
                contentDescription = "$abbreviation logo",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
            )
        }
    } else {
        Box(
            modifier = Modifier
                .size(sizeDp.dp)
                .clip(RoundedCornerShape((sizeDp / 4).dp))
                .background(Color(palette.glassSurfaceStrong))
                .border(
                    width = 1.dp,
                    color = parseColorHex(colorHex, Color(palette.primaryColor)),
                    shape = RoundedCornerShape((sizeDp / 4).dp),
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = abbreviation,
                color = Color(palette.textPrimary),
                fontWeight = FontWeight.ExtraBold,
                fontSize = if (sizeDp >= 42) 12.sp else 10.sp,
                maxLines = 1,
            )
        }
    }
}

@Preview(name = "Phone", device = Devices.PHONE)
@Preview(name = "Tablet", device = Devices.TABLET)
@Composable
private fun CourtsideFinalPreview() {
    val now = Instant.parse("2026-12-24T05:30:00Z")
    val celtics = NbaTeams.ALL.first { it.abbreviation == "BOS" }
    val bulls = NbaTeams.ALL.first { it.abbreviation == "CHI" }
    val warriors = NbaTeams.ALL.first { it.abbreviation == "GSW" }
    val sampleGame = NbaGame(
        id = "401910177",
        startTime = Instant.parse("2026-12-24T00:30:00Z"),
        state = GameState.POST,
        statusText = "Final",
        period = 4,
        displayClock = "0.0",
        homeTeamId = celtics.id,
        homeAbbreviation = celtics.abbreviation,
        homeName = celtics.name,
        homeScore = "116",
        homeColorHex = celtics.primaryColorHex,
        homeRecord = "19-10",
        awayTeamId = bulls.id,
        awayAbbreviation = bulls.abbreviation,
        awayName = bulls.name,
        awayScore = "108",
        awayColorHex = bulls.primaryColorHex,
        awayRecord = "13-16",
        venue = "TD Garden",
        broadcast = "ESPN",
    )
    val nextGame = NbaGame(
        id = "401910199",
        startTime = Instant.parse("2026-12-25T00:30:00Z"),
        state = GameState.PRE,
        statusText = "Fri, Dec 25",
        period = 0,
        displayClock = "",
        homeTeamId = warriors.id,
        homeAbbreviation = warriors.abbreviation,
        homeName = warriors.name,
        homeScore = "",
        homeColorHex = warriors.primaryColorHex,
        homeRecord = "",
        awayTeamId = celtics.id,
        awayAbbreviation = celtics.abbreviation,
        awayName = celtics.name,
        awayScore = "",
        awayColorHex = celtics.primaryColorHex,
        awayRecord = "",
        venue = "Chase Center",
        broadcast = "ESPN",
    )
    val mvp = BestPerformer(
        name = "Jayson Tatum",
        shortName = "J. Tatum",
        teamId = celtics.id,
        teamAbbreviation = celtics.abbreviation,
        points = 31,
        rebounds = 6,
        assists = 7,
        steals = 2,
        threePointers = "5-9",
        plusMinus = "+14",
    )
    HeatCentralScreen(
        uiState = HeatCentralUiState(
            selectedTeam = celtics,
            themePreset = WidgetThemePreset.COURTSIDE,
            widgetState = WidgetDisplayState.RecentFinalGame(
                team = celtics,
                game = sampleGame,
                bestPerformer = mvp,
                nextGame = nextGame,
                isWin = true,
                cutoffPht = ZonedDateTime.parse("2026-12-24T15:00:00+08:00"),
                updatedAt = now,
            ),
        ),
        isConfigureMode = false,
        canPinWidget = true,
        hasExistingWidget = false,
        onSelectTeam = {},
        onSelectThemePreset = {},
        onSelectGlassIntensity = {},
        onKeepFinalAfterCutoffChange = {},
        onRefresh = {},
        onSearchChange = {},
        onConferenceChange = {},
        onPinWidget = {},
        onDoneConfiguring = {},
        onOpenSettings = {},
    )
}
