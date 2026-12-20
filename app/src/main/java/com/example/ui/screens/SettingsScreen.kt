package com.example.ui.screens

import android.Manifest
import android.app.role.RoleManager
import android.content.Intent
import android.os.Build
import android.telecom.TelecomManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PhoneInTalk
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Science
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.model.AmanSettings
import com.example.model.AppDesignDirection
import com.example.model.AppLanguage
import com.example.model.MicTestStatus
import com.example.model.SensitivityLevel
import com.example.model.ThemeMode
import com.example.ui.components.LiquidGlassCard
import com.example.ui.components.LiquidGlassPill
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalLiquidGlass

import androidx.compose.material.icons.filled.Tune
import java.util.Locale

@Composable
fun SettingsScreen(
    settings: AmanSettings,
    isDefaultDialer: Boolean,
    onRefreshDefaultDialer: () -> Unit,
    denoiserEngine: Pair<String, Boolean>,
    verifierEngine: Pair<String, Boolean>,
    antiSpoofEngine: Pair<String, Boolean> = "Pyvo 1.7" to false,
    onSetLanguage: (AppLanguage) -> Unit,
    onSetThemeMode: (ThemeMode) -> Unit,
    onSetDesignDirection: (AppDesignDirection) -> Unit = {},
    onOpenAdbPairing: () -> Unit = {},
    onSetFamilySafeWord: (String) -> Unit,
    onSetSensitivity: (SensitivityLevel) -> Unit,
    onSetLiveNotesEnabled: (Boolean) -> Unit,
    onSetKeywordWatchEnabled: (Boolean) -> Unit = {},
    onAddKeyword: (String) -> Unit = {},
    onRemoveKeyword: (String) -> Unit = {},
    onSetAiContextAnalysisEnabled: (Boolean) -> Unit = {},
    onSetGeminiApiKey: (String) -> Unit = {},
    speechModelReady: Boolean = false,
    speechModelProgress: Float = -1f,
    speechModelError: String? = null,
    onDownloadSpeechModel: () -> Unit = {},
    onOpenMicTest: () -> Unit,
    onOpenDemoMode: () -> Unit,
    onOpenTestLab: () -> Unit = {},
    onDeleteAllVoiceData: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val glass = LocalLiquidGlass.current
    val context = LocalContext.current

    var safeWordInput by remember { mutableStateOf(settings.familySafeWord) }
    var showWipeConfirm by remember { mutableStateOf(false) }
    var keywordInput by remember { mutableStateOf("") }
    var geminiInput by remember { mutableStateOf(settings.geminiApiKey) }
    var showGeminiKey by remember { mutableStateOf(false) }

    LaunchedEffect(settings.familySafeWord) {
        if (safeWordInput != settings.familySafeWord) {
            safeWordInput = settings.familySafeWord
        }
    }

    val roleLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        onRefreshDefaultDialer()
    }

    fun launchDialerRoleRequest() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val rm = context.getSystemService(RoleManager::class.java)
                if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_DIALER) &&
                    !rm.isRoleHeld(RoleManager.ROLE_DIALER)
                ) {
                    roleLauncher.launch(rm.createRequestRoleIntent(RoleManager.ROLE_DIALER))
                }
            } else {
                @Suppress("DEPRECATION")
                val intent = Intent(TelecomManager.ACTION_CHANGE_DEFAULT_DIALER).putExtra(
                    TelecomManager.EXTRA_CHANGE_DEFAULT_DIALER_PACKAGE_NAME,
                    context.packageName
                )
                roleLauncher.launch(intent)
            }
        } catch (_: Exception) {
            onRefreshDefaultDialer()
        }
    }

    val dialerPermissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // Android may reject ROLE_DIALER until the sensitive phone permissions
        // are granted, so always request the role only after this callback.
        launchDialerRoleRequest()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = tr(lang, "الإعدادات والخصوصية", "Settings & Privacy"),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground
        )

        // Language & Theme Glass Card
        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(
                    text = tr(lang, "اللغة والمظهر", "Language & Appearance"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    SegmentedGlassOption(
                        label = "العربية (RTL)",
                        selected = settings.language == AppLanguage.AR,
                        onClick = { onSetLanguage(AppLanguage.AR) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lang_arabic_button")
                    )
                    SegmentedGlassOption(
                        label = "English (LTR)",
                        selected = settings.language == AppLanguage.EN,
                        onClick = { onSetLanguage(AppLanguage.EN) },
                        modifier = Modifier
                            .weight(1f)
                            .testTag("lang_english_button")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SegmentedGlassOption(
                        label = tr(lang, "داكن", "Dark"),
                        selected = settings.themeMode == ThemeMode.DARK,
                        onClick = { onSetThemeMode(ThemeMode.DARK) },
                        modifier = Modifier.weight(1f).testTag("theme_dark_button")
                    )
                    SegmentedGlassOption(
                        label = tr(lang, "فاتح", "Light"),
                        selected = settings.themeMode == ThemeMode.LIGHT,
                        onClick = { onSetThemeMode(ThemeMode.LIGHT) },
                        modifier = Modifier.weight(1f).testTag("theme_light_button")
                    )
                    SegmentedGlassOption(
                        label = tr(lang, "النظام", "System"),
                        selected = settings.themeMode == ThemeMode.SYSTEM,
                        onClick = { onSetThemeMode(ThemeMode.SYSTEM) },
                        modifier = Modifier.weight(1f).testTag("theme_system_button")
                    )
                }
            }
        }

        // App look / design direction card
        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(lang, "شكل التطبيق", "App look"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = tr(
                        lang,
                        "اتجاهات مسطّحة: ألوان مصمتة وحواف حادة، من غير زجاج ولا لمعان.",
                        "Flat directions: solid colours and sharp edges, no glass or gloss."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
                AppDesignDirection.entries.chunked(2).forEach { pair ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        pair.forEach { direction ->
                            SegmentedGlassOption(
                                label = if (lang == AppLanguage.AR) direction.labelAr else direction.labelEn,
                                selected = settings.designDirection == direction,
                                onClick = { onSetDesignDirection(direction) },
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("design_direction_${direction.key}")
                            )
                        }
                        if (pair.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
            }
        }

        // Family Safe Word Card
        LiquidGlassCard(cornerRadius = 24.dp, accentTint = glass.listening, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Lock, contentDescription = null, tint = glass.listening, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(lang, "كلمة الأمان العائلية", "Family Safe Word"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = tr(
                        lang,
                        "كلمة سرية متفق عليها مع عائلتك؛ تظهر بزر سريع للتحقق أثناء المكالمات المشبوهة.",
                        "A secret word shared with family; shown as a quick verification action during suspicious calls."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedTextField(
                        value = safeWordInput,
                        onValueChange = { safeWordInput = it },
                        singleLine = true,
                        placeholder = { Text(tr(lang, "مثال: نخلة جدة", "e.g. Blue Cedar")) },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("family_safe_word_input")
                    )
                    Button(
                        onClick = { onSetFamilySafeWord(safeWordInput) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.testTag("save_safe_word_button")
                    ) {
                        Text(tr(lang, "حفظ", "Save"))
                    }
                }
            }
        }

        // Detection Sensitivity & Live Notes
        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = tr(lang, "حساسية الكشف", "Detection Sensitivity"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    SegmentedGlassOption(
                        label = tr(lang, "منخفضة", "Low"),
                        selected = settings.sensitivity == SensitivityLevel.LOW,
                        onClick = { onSetSensitivity(SensitivityLevel.LOW) },
                        modifier = Modifier.weight(1f).testTag("sensitivity_low")
                    )
                    SegmentedGlassOption(
                        label = tr(lang, "متوازنة", "Balanced"),
                        selected = settings.sensitivity == SensitivityLevel.BALANCED,
                        onClick = { onSetSensitivity(SensitivityLevel.BALANCED) },
                        modifier = Modifier.weight(1f).testTag("sensitivity_balanced")
                    )
                    SegmentedGlassOption(
                        label = tr(lang, "عالية", "High"),
                        selected = settings.sensitivity == SensitivityLevel.HIGH,
                        onClick = { onSetSensitivity(SensitivityLevel.HIGH) },
                        modifier = Modifier.weight(1f).testTag("sensitivity_high")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr(lang, "ملاحظات التحليل المباشر", "Live Call Notes Feed"),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = tr(
                                lang,
                                "عرض فقاعات زمنية قصيرة وهادئة أثناء المكالمة",
                                "Show short, calm timestamped bubbles during calls"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.subtleText
                        )
                    }
                    Switch(
                        checked = settings.liveNotesEnabled,
                        onCheckedChange = onSetLiveNotesEnabled,
                        modifier = Modifier.testTag("toggle_live_notes_switch")
                    )
                }
            }
        }

        // Live call context: on-device transcript, watched words, optional AI read.
        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = tr(lang, "تحليل كلام المكالمة", "Live call context"),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr(lang, "تنبيه الكلمات الحساسة", "Sensitive-word alerts"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = tr(
                                lang,
                                "الكلام يتحول لنص على الجهاز، وأول ما كلمة من القايمة تتقال بيجيلك تنبيه فوري",
                                "Speech is transcribed on the device; the moment a watched word is said you get an instant alert"
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.subtleText
                        )
                    }
                    Switch(
                        checked = settings.keywordWatchEnabled,
                        onCheckedChange = onSetKeywordWatchEnabled,
                        modifier = Modifier.testTag("toggle_keyword_watch")
                    )
                }

                if (settings.keywordWatchEnabled) {
                    settings.keywords.forEach { keyword ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = keyword,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            TextButton(onClick = { onRemoveKeyword(keyword) }) {
                                Text(tr(lang, "حذف", "Remove"), color = glass.subtleText)
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = keywordInput,
                            onValueChange = { keywordInput = it.take(30) },
                            label = { Text(tr(lang, "كلمة جديدة", "New word")) },
                            singleLine = true,
                            modifier = Modifier.weight(1f).testTag("keyword_input")
                        )
                        TextButton(
                            onClick = {
                                if (keywordInput.isNotBlank()) {
                                    onAddKeyword(keywordInput)
                                    keywordInput = ""
                                }
                            },
                            modifier = Modifier.testTag("keyword_add")
                        ) {
                            Text(tr(lang, "إضافة", "Add"), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                    if (!speechModelReady && com.example.BuildConfig.DEBUG) {
                        Text(
                            text = when {
                                speechModelProgress >= 2f -> tr(lang, "بيتم فك الضغط…", "Unpacking…")
                                speechModelProgress >= 0f -> tr(
                                    lang,
                                    "بنزّل موديل الكلام العربي: ${(speechModelProgress * 100).toInt()}%",
                                    "Downloading the Arabic speech model: ${(speechModelProgress * 100).toInt()}%"
                                )
                                else -> tr(
                                    lang,
                                    "محتاج تنزّل موديل الكلام العربي مرة واحدة (حوالي 100 ميجا) — بعده بيشتغل من غير نت",
                                    "Download the Arabic speech model once (~100 MB). After that it works offline."
                                )
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.subtleText
                        )
                        if (!speechModelError.isNullOrBlank()) {
                            Text(
                                text = tr(
                                    lang,
                                    "التحميل ما نجحش: $speechModelError",
                                    "Download failed: $speechModelError"
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        TextButton(
                            onClick = onDownloadSpeechModel,
                            modifier = Modifier.testTag("speech_model_download")
                        ) {
                            Text(tr(lang, "تنزيل الموديل", "Download the model"), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr(lang, "تحليل بالـAI (Gemini)", "AI read of the call (Gemini)"),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = tr(
                                lang,
                                "نص المكالمة بيتبعت لجوجل بمفتاحك انت، ومفيش صوت بيتبعت. سيبها مقفولة لو مش عايز",
                                "The transcript is sent to Google with your own key; no audio is sent. Leave it off if you prefer."
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = glass.subtleText
                        )
                    }
                    Switch(
                        checked = settings.aiContextAnalysisEnabled,
                        onCheckedChange = onSetAiContextAnalysisEnabled,
                        modifier = Modifier.testTag("toggle_ai_context")
                    )
                }

                if (settings.aiContextAnalysisEnabled) {
                    OutlinedTextField(
                        value = geminiInput,
                        onValueChange = { geminiInput = it.trim() },
                        label = { Text(tr(lang, "مفتاح Gemini API", "Gemini API key")) },
                        singleLine = true,
                        visualTransformation = if (showGeminiKey) androidx.compose.ui.text.input.VisualTransformation.None
                        else androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().testTag("gemini_key_input")
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(onClick = { showGeminiKey = !showGeminiKey }) {
                            Text(
                                tr(lang, if (showGeminiKey) "إخفاء" else "إظهار", if (showGeminiKey) "Hide" else "Show"),
                                color = glass.subtleText
                            )
                        }
                        TextButton(
                            onClick = { onSetGeminiApiKey(geminiInput) },
                            modifier = Modifier.testTag("gemini_key_save")
                        ) {
                            Text(tr(lang, "حفظ المفتاح", "Save key"), color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            }
        }

        // Tools: Mic Test, Default Dialer, Demo Mode
        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    text = tr(lang, "أدوات الاتصال والاختبار", "Dialer & Diagnostics"),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                val micStatusText = when (settings.micTestStatus) {
                    MicTestStatus.SUPPORTED -> tr(lang, "مدعوم", "Supported")
                    MicTestStatus.SILENCED -> tr(lang, "مكتوم/غير مدعوم", "Silenced")
                    MicTestStatus.UNKNOWN -> tr(lang, "لم يُختبر", "Not tested")
                }

                ActionSettingsRow(
                    icon = Icons.Filled.Mic,
                    title = tr(lang, "اختبار الميكروفون أثناء المكالمة", "Mic Test During Call"),
                    subtitle = "${tr(lang, "الحالة:", "Status:")} $micStatusText",
                    actionLabel = tr(lang, "اختبار", "Test"),
                    onClick = onOpenMicTest,
                    testTag = "settings_mic_test_button"
                )

                ActionSettingsRow(
                    icon = Icons.Filled.PhoneInTalk,
                    title = tr(lang, "تطبيق الاتصال الأساسي", "Default Phone App"),
                    subtitle = if (isDefaultDialer) {
                        tr(
                            lang,
                            "مفعّل — أمان يعرض شاشة الاتصال الكاملة للمكالمات الواردة والصادرة",
                            "Active — Aman renders the full-screen native call UI"
                        )
                    } else {
                        tr(
                            lang,
                            "لتشغيل واجهة أمان الكاملة للرد والاتصال فوق شاشة القفل",
                            "Enable Aman's full-screen incoming & outgoing call UI"
                        )
                    },
                    actionLabel = if (isDefaultDialer) tr(lang, "مفعّل ✓", "Active ✓") else tr(lang, "تفعيل", "Set"),
                    onClick = {
                        if (!isDefaultDialer) {
                            dialerPermissionsLauncher.launch(
                                arrayOf(
                                    Manifest.permission.CALL_PHONE,
                                    Manifest.permission.READ_PHONE_STATE,
                                    Manifest.permission.READ_CALL_LOG,
                                    Manifest.permission.WRITE_CALL_LOG,
                                    Manifest.permission.ANSWER_PHONE_CALLS,
                                    Manifest.permission.READ_PHONE_NUMBERS
                                )
                            )
                        } else {
                            onRefreshDefaultDialer()
                        }
                    },
                    testTag = "settings_default_dialer_button"
                )

                ActionSettingsRow(
                    icon = Icons.Filled.Science,
                    title = tr(lang, "الوضع التجريبي (ملفان صوتيان)", "Demo Mode (Real vs Suspect Audio)"),
                    subtitle = tr(
                        lang,
                        "اختبر خط التحليل الكامل بدون مكالمة حقيقية",
                        "Replay real vs suspect audio through the live pipeline"
                    ),
                    actionLabel = tr(lang, "فتح", "Open"),
                    onClick = onOpenDemoMode,
                    testTag = "settings_demo_mode_button"
                )

                val calLabel = settings.antiSpoofThreshold?.let {
                    tr(
                        lang,
                        "مؤشر الكاشف: مُعاير (${String.format(Locale.US, "%.2f", it)})",
                        "Detector indicator: calibrated (${String.format(Locale.US, "%.2f", it)})"
                    )
                } ?: tr(
                    lang,
                    "مؤشر الكاشف: غير مُعاير",
                    "Detector indicator: not calibrated"
                )

                ActionSettingsRow(
                    icon = Icons.Filled.Tune,
                    title = tr(lang, "مختبر الاختبار والمعايرة (Test Lab)", "Test Lab & Threshold Calibration"),
                    subtitle = "$calLabel • ${tr(lang, "تسجيل مقاطع خام وتصدير WAV + CSV", "Record raw clips & export WAV + CSV")}",
                    actionLabel = tr(lang, "المختبر", "Test Lab"),
                    onClick = onOpenTestLab,
                    testTag = "settings_test_lab_button"
                )
            }
        }

        // On-Device ML Models Status
        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Memory, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(lang, "محركات الصوت على الجهاز (ONNX / DSP)", "On-Device Audio Engines (ONNX / DSP)"),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = "• Anti-Spoof: ${antiSpoofEngine.first}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = if (antiSpoofEngine.second) glass.safe else glass.subtleText
                )
                Text(
                    text = "• Denoiser: ${denoiserEngine.first}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = if (denoiserEngine.second) glass.safe else glass.subtleText
                )
                Text(
                    text = "• Verifier: ${verifierEngine.first}",
                    style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                    color = if (verifierEngine.second) glass.safe else glass.subtleText
                )
                Text(
                    text = tr(
                        lang,
                        "لتفعيل نماذج ONNX العصبية ضع الملفات في: assets/models/pyvo17_fp16.onnx أو استورد ملف pyvo17_fp16.onnx من داخل «مختبر الاختبار والمعايرة»",
                        "Place the Pyvo model in assets/models/pyvo17_fp16.onnx (or import pyvo17_fp16.onnx directly inside Test Lab)"
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.subtleText
                )
            }
        }

        // Direct far-end call audio (in-app ADB pairing, no helper app)
        LiquidGlassCard(
            cornerRadius = 24.dp,
            accentTint = glass.listening,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PhoneInTalk, contentDescription = null, tint = glass.listening, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(lang, "سماع صوت الطرف الآخر", "Hear the other caller"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = tr(
                        lang,
                        "أندرويد بيمنع أي تطبيق من سماع صوت الطرف الآخر. أمان بيقرن نفسه بالموبايل مرة واحدة من جوه التطبيق (تصحيح أخطاء لاسلكي + كود 6 أرقام) وبعد كده بيسمع المكالمة مباشرة من غير أي تطبيق مساعد.",
                        "Android blocks any app from hearing the other party. Aman pairs itself with the phone once, inside the app (wireless debugging + a 6-digit code), then hears the call directly with no helper app."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
                TextButton(onClick = onOpenAdbPairing, modifier = Modifier.testTag("open_adb_pairing_button")) {
                    Text(
                        text = tr(lang, "إقران الجهاز مع أمان", "Pair the phone with Aman"),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }

        // Privacy note + Wipe All Data
        LiquidGlassCard(cornerRadius = 24.dp, accentTint = glass.safe, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PrivacyTip, contentDescription = null, tint = glass.safe, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = tr(lang, "الخصوصية", "Privacy"),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                Text(
                    text = tr(
                        lang,
                        "كل التحليل بيتم على جهازك: البصمة الصوتية وكشف الصوت المُصنَّع. صوت المكالمة مبيتبعتش لأي سيرفر أو خدمة خارجية.",
                        "All analysis runs on your phone: the voiceprint and the synthetic-voice detection. Call audio is never sent to any server or outside service."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
            }
        }

        Button(
            onClick = { showWipeConfirm = true },
            colors = ButtonDefaults.buttonColors(
                containerColor = glass.danger.copy(alpha = 0.20f),
                contentColor = glass.danger
            ),
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .testTag("delete_all_voice_data_button")
        ) {
            Icon(Icons.Filled.DeleteForever, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(
                text = tr(lang, "حذف جميع البصمات والبيانات الصوتية", "Delete All Voice Data"),
                fontWeight = FontWeight.Bold
            )
        }
    }

    if (showWipeConfirm) {
        AlertDialog(
            onDismissRequest = { showWipeConfirm = false },
            title = { Text(tr(lang, "حذف جميع البيانات الصوتية؟", "Delete All Voice Data?")) },
            text = {
                Text(
                    tr(
                        lang,
                        "سيتم مسح جميع البصمات الصوتية المحفوظة وسجل المكالمات المحللة من جهازك نهائياً.",
                        "This permanently removes all enrolled local voiceprints and call analysis history from this device."
                    )
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteAllVoiceData()
                        showWipeConfirm = false
                    }
                ) {
                    Text(tr(lang, "حذف الكل", "Delete All"), color = glass.danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { showWipeConfirm = false }) {
                    Text(tr(lang, "إلغاء", "Cancel"))
                }
            }
        )
    }
}

@Composable
private fun SegmentedGlassOption(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    LiquidGlassPill(
        onClick = onClick,
        accentTint = if (selected) MaterialTheme.colorScheme.primary else null,
        modifier = modifier
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge,
            color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
            modifier = Modifier
                .align(Alignment.Center)
                .padding(vertical = 10.dp, horizontal = 8.dp)
        )
    }
}

@Composable
private fun ActionSettingsRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    actionLabel: String,
    onClick: () -> Unit,
    testTag: String
) {
    val glass = LocalLiquidGlass.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(10.dp))
            Column {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        LiquidGlassPill(
            onClick = onClick,
            accentTint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.testTag(testTag)
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }
    }
}
