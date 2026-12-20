package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.adb.AdbLinkState
import com.example.adb.AdbPairingNotifier
import com.example.adb.AdbPortDiscovery
import com.example.adb.AdbStatus
import com.example.adb.WirelessDebuggingLauncher
import com.example.model.AppLanguage
import com.example.ui.components.LiquidGlassCard
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAmanDirection
import com.example.ui.theme.LocalLiquidGlass

/**
 * Pairing, reduced to one button.
 *
 * Tap the button, land on the phone's Wireless debugging screen, tap "Pair device with
 * pairing code", then type the six digits into the notification Aman posts. The host and
 * the port are found by the app; the manual fields exist only behind "متقدم".
 */
@Composable
fun AdbPairingScreen(
    status: AdbStatus,
    busy: Boolean,
    message: String,
    onPair: (host: String, pairingPort: Int, connectPort: Int, code: String) -> Unit,
    onGrant: () -> Unit,
    onVerify: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val glass = LocalLiquidGlass.current
    val tokens = LocalAmanDirection.current
    val context = LocalContext.current

    var code by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("127.0.0.1") }
    // Never prefill the pairing field with a value that is really the connect port: that is
    // exactly what produced the TLS handshake_failure in the previous build.
    var pairingPort by remember {
        mutableStateOf(
            if (status.pairingPort > 0 && status.pairingPort != status.connectPort) {
                status.pairingPort.toString()
            } else {
                ""
            }
        )
    }
    var connectPort by remember {
        mutableStateOf(if (status.connectPort > 0) status.connectPort.toString() else "")
    }
    var showAdvanced by remember { mutableStateOf(false) }
    var localHint by remember { mutableStateOf("") }
    // What the app itself sees, so nobody has to guess why pairing failed.
    var discoveryText by remember { mutableStateOf("بيدوّر على خدمة الإقران…") }
    var discoveryTick by remember { mutableStateOf(0) }

    LaunchedEffect(discoveryTick) {
        discoveryText = "بيدوّر على خدمة الإقران…"
        val service = AdbPortDiscovery.findPairingService(context)
        discoveryText = if (service != null) {
            "الاكتشاف: لقى خدمة الإقران على ${service.host ?: "127.0.0.1"}:${service.port}"
        } else {
            "الاكتشاف: مفيش خدمة إقران ظاهرة دلوقتي. افتح «إقران الجهاز بكود إقران» وسيب البوب-أب مفتوح، واضغط «جرّب الاكتشاف تاني»."
        }
    }

    val paired = status.state == AdbLinkState.PAIRED
    // "Paired" is only worth the green colour when a shell round-trip actually answered.
    val accent = when {
        status.state == AdbLinkState.PAIRED && status.reachable -> glass.safe
        status.state == AdbLinkState.PAIRED -> glass.danger
        status.state == AdbLinkState.ERROR -> glass.danger
        else -> tokens.inkMuted
    }

    val notifPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    fun openWirelessDebugging() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // The notification is posted first, so it is already waiting when the code appears.
        AdbPairingNotifier.start(
            context = context,
            host = host,
            pairingPort = pairingPort.toIntOrNull() ?: 0,
            connectPort = connectPort.toIntOrNull() ?: 0
        )
        val opened = WirelessDebuggingLauncher.open(context)
        localHint = if (opened) {
            "افتح «إقران الجهاز بكود إقران» واكتب الأرقام الستة في الإشعار"
        } else {
            "مش قادر أفتح الشاشة — افتحها من الإعدادات ← خيارات المطوّر ← تصحيح الأخطاء اللاسلكي"
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp)
            .padding(top = 12.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack, modifier = Modifier.testTag("adb_pairing_back")) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = tr(lang, "رجوع", "Back"),
                    tint = MaterialTheme.colorScheme.onBackground
                )
            }
            Spacer(Modifier.width(4.dp))
            Text(
                text = tr(lang, "إقران الجهاز مع أمان", "Pair the phone with Aman"),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(lang, "١) اضغط الزرار اللي تحت", "1) Tap the button below"),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = tr(lang, "٢) اضغط «إقران الجهاز بكود إقران»", "2) Tap \"Pair device with pairing code\""),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = tr(lang, "٣) اكتب الـ6 أرقام في الإشعار", "3) Type the 6 digits into the notification"),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        Button(
            onClick = { openWirelessDebugging() },
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.accent,
                contentColor = tokens.onAccent
            ),
            shape = RoundedCornerShape(tokens.radius(14.dp)),
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp)
                .testTag("open_wireless_debugging_button")
        ) {
            Text(
                text = tr(lang, "افتح إعدادات الإقران", "Open the pairing settings"),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
        }

        LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectionContainer {
                    Text(
                        text = discoveryText,
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.subtleText,
                        modifier = Modifier.testTag("adb_discovery_readout")
                    )
                }
                TextButton(
                    onClick = { discoveryTick++ },
                    modifier = Modifier.testTag("adb_discovery_retry")
                ) {
                    Text(
                        text = tr(lang, "جرّب الاكتشاف تاني", "Run discovery again"),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
            }
        }

        TextButton(
            onClick = {
                AdbPairingNotifier.start(
                    context = context,
                    host = host,
                    pairingPort = pairingPort.toIntOrNull() ?: 0,
                    connectPort = connectPort.toIntOrNull() ?: 0
                )
                localHint = "الإشعار ظهر — اكتب الـ6 أرقام جواه"
            },
            modifier = Modifier.testTag("adb_notification_pair_button")
        ) {
            Text(
                text = tr(lang, "الإشعار مش ظاهر؟ اضغط هنا لعرضه", "No notification? Tap here to show it"),
                color = glass.subtleText,
                style = MaterialTheme.typography.labelMedium
            )
        }

        if (paired) {
            TextButton(onClick = onVerify, modifier = Modifier.testTag("adb_verify_button")) {
                Text(
                    text = tr(lang, "حدّث الاتصال وجرّبه دلوقتي", "Refresh and test the connection now"),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        if (paired) {
            TextButton(onClick = onGrant, modifier = Modifier.testTag("adb_grant_button")) {
                Text(
                    text = tr(lang, "منح أمان صلاحية تشغيل التصحيح بعد الريستارت", "Let Aman re-enable debugging after a reboot"),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }

        LiquidGlassCard(cornerRadius = 24.dp, accentTint = accent, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = when (status.state) {
                        AdbLinkState.PAIRED -> if (status.reachable) {
                            tr(lang, "مقرون — الاتصال شغّال ✓", "Paired — connection is up ✓")
                        } else {
                            tr(lang, "مقرون — الاتصال واقف", "Paired — connection is down")
                        }
                        AdbLinkState.ERROR -> tr(lang, "فشل الإقران", "Pairing failed")
                        AdbLinkState.NOT_PAIRED -> tr(lang, "غير مقرون", "Not paired")
                    },
                    style = MaterialTheme.typography.titleSmall,
                    color = accent
                )
                if (status.detail.isNotBlank()) {
                    Text(status.detail, style = MaterialTheme.typography.bodySmall, color = glass.subtleText)
                }
                if (localHint.isNotBlank()) {
                    Text(localHint, style = MaterialTheme.typography.bodySmall, color = glass.subtleText)
                }
                if (message.isNotBlank()) {
                    Text(message, style = MaterialTheme.typography.bodySmall, color = glass.subtleText)
                }
                if (status.endpoint.isNotBlank() || status.detail.isNotBlank()) {
                    SelectionContainer {
                        Text(
                            text = "log: endpoint=${status.endpoint.ifBlank { "-" }} state=${status.state} reachable=${status.reachable} detail=${status.detail}",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFamily),
                            color = glass.subtleText,
                            modifier = Modifier.testTag("adb_pairing_log_line")
                        )
                    }
                }
            }
        }

        TextButton(
            onClick = { showAdvanced = !showAdvanced },
            modifier = Modifier.testTag("adb_pairing_advanced_toggle")
        ) {
            Text(
                text = if (showAdvanced) {
                    tr(lang, "إخفاء الإعدادات اليدوية", "Hide manual settings")
                } else {
                    tr(lang, "متقدم: إدخال الكود والمنافذ يدويًا", "Advanced: type the code and ports by hand")
                },
                color = glass.subtleText,
                style = MaterialTheme.typography.labelSmall
            )
        }

        if (showAdvanced) {
            LiquidGlassCard(cornerRadius = 24.dp, modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = code,
                        onValueChange = { input -> code = input.filter { it.isDigit() }.take(6) },
                        label = { Text(tr(lang, "كود الإقران (6 أرقام)", "Pairing code (6 digits)")) },
                        singleLine = true,
                        enabled = !busy,
                        textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adb_pairing_code_field")
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = host,
                            onValueChange = { host = it.take(40) },
                            label = { Text(tr(lang, "العنوان (IP)", "Address (IP)")) },
                            singleLine = true,
                            enabled = !busy,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                            modifier = Modifier
                                .weight(1.4f)
                                .testTag("adb_pairing_host_field")
                        )
                        OutlinedTextField(
                            value = pairingPort,
                            onValueChange = { input -> pairingPort = input.filter { c -> c.isDigit() }.take(5) },
                            label = { Text(tr(lang, "منفذ الإقران", "Pairing port")) },
                            singleLine = true,
                            enabled = !busy,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("adb_pairing_port_field")
                        )
                    }
                    OutlinedTextField(
                        value = connectPort,
                        onValueChange = { input -> connectPort = input.filter { c -> c.isDigit() }.take(5) },
                        label = { Text(tr(lang, "منفذ الاتصال (اختياري)", "Connect port (optional)")) },
                        singleLine = true,
                        enabled = !busy,
                        textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("adb_connect_port_field")
                    )
                    Button(
                        onClick = {
                            onPair(host, pairingPort.toIntOrNull() ?: 0, connectPort.toIntOrNull() ?: 0, code)
                        },
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = tokens.surfaceInset,
                            contentColor = tokens.ink
                        ),
                        shape = RoundedCornerShape(tokens.radius(14.dp)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("adb_pair_button")
                    ) {
                        Text(
                            text = if (busy) tr(lang, "بيقرن…", "Pairing…") else tr(lang, "إقران يدوي", "Pair manually"),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
            }
        }
    }
}
