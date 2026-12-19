package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.adb.AdbLinkState
import com.example.adb.AdbPairingNotifier
import com.example.adb.AdbPortDiscovery
import com.example.adb.AdbStatus
import com.example.model.AppLanguage
import com.example.ui.components.LiquidGlassCard
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAmanDirection
import com.example.ui.theme.LocalLiquidGlass
import kotlinx.coroutines.launch

/**
 * One-time pairing with the phone's own Wireless debugging.
 *
 * The phone shows a dialog with exactly two things: a six-digit pairing code and an
 * "IP address & Port" line. Both go here, typed by the user, so pairing never depends on
 * mDNS discovery working (it often does not on the device's own interface). Automatic
 * discovery stays as a helper button, never as a blocker.
 *
 * The connect port is a different number, shown on the main Wireless debugging screen; it
 * is optional here because it is discovered after pairing, and the app says so when it
 * cannot find it.
 */
@Composable
fun AdbPairingScreen(
    status: AdbStatus,
    busy: Boolean,
    message: String,
    onPair: (host: String, pairingPort: Int, connectPort: Int, code: String) -> Unit,
    onGrant: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val glass = LocalLiquidGlass.current
    val tokens = LocalAmanDirection.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var code by remember { mutableStateOf("") }
    var host by remember { mutableStateOf("127.0.0.1") }
    var pairingPort by remember {
        mutableStateOf(if (status.pairingPort > 0) status.pairingPort.toString() else "")
    }
    var connectPort by remember {
        mutableStateOf(if (status.connectPort > 0) status.connectPort.toString() else "")
    }
    var discovering by remember { mutableStateOf(false) }
    var localHint by remember { mutableStateOf("") }
    val notifPermission = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }
    fun startNotificationPairing() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        AdbPairingNotifier.start(
            context = context,
            host = host,
            pairingPort = pairingPort.toIntOrNull() ?: 0,
            connectPort = connectPort.toIntOrNull() ?: 0
        )
        localHint = "الإشعار ظهر — اكتب الـ6 أرقام جواه وهو هيكمّل الإقران لوحده"
    }
    
    val paired = status.state == AdbLinkState.PAIRED
    val accent = when (status.state) {
        AdbLinkState.PAIRED -> glass.safe
        AdbLinkState.ERROR -> glass.danger
        AdbLinkState.NOT_PAIRED -> tokens.inkMuted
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
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = tr(lang, "في بوب-أب «إقران الجهاز بكود إقران» هتلاقي حاجتين بس:", "In the \"Pair device with pairing code\" dialog you will see two things:"),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
                Text(
                    text = tr(
                        lang,
                        "• «رمز إقران Wi-Fi» = 6 أرقام → خانة الكود\n• «عنوان IP والمنفذ» = 192.168.1.7:34151 → الـIP في خانة العنوان، والرقم اللي بعد النقطتين في خانة منفذ الإقران",
                        "• \"Wi-Fi pairing code\" = 6 digits → the code field\n• \"IP address & port\" = 192.168.1.7:34151 → IP in the address field, the number after the colon in the pairing-port field"
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
                Text(
                    text = tr(
                        lang,
                        "منفذ الاتصال حاجة تانية: موجود في شاشة «تصحيح الأخطاء اللاسلكي» الرئيسية (مش في البوب-أب). سيبه فاضي وأمان هيلاقيه، أو اكتبه لو عرفه.",
                        "The connect port is different: it is on the main Wireless debugging screen, not in the dialog. Leave it empty and Aman will find it, or type it if you know it."
                    ),
                    style = MaterialTheme.typography.labelSmall,
                    color = glass.subtleText
                )
            }
        }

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
                        onValueChange = { pairingPort = it.filter { c -> c.isDigit() }.take(5) },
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
                    onValueChange = { connectPort = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text(tr(lang, "منفذ الاتصال (اختياري)", "Connect port (optional)")) },
                    singleLine = true,
                    enabled = !busy,
                    textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = JetBrainsMonoFamily),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adb_connect_port_field")
                )
                TextButton(
                    onClick = {
                        scope.launch {
                            discovering = true
                            localHint = ""
                            val p = AdbPortDiscovery.findPairingPort(context)
                            val c = AdbPortDiscovery.findConnectPort(context)
                            if (p != null) pairingPort = p.toString()
                            if (c != null) connectPort = c.toString()
                            localHint = when {
                                p != null && c != null -> "الاكتشاف لقى المنفذين ✓"
                                p != null -> "الاكتشاف لقى منفذ الإقران، ومنفذ الاتصال لأ — اكتبه من شاشة التصحيح اللاسلكي"
                                else -> "الاكتشاف مالقيش حاجة — اكتب المنفذين من الشاشة زي ما هو مكتوب"
                            }
                            discovering = false
                        }
                    },
                    enabled = !busy && !discovering,
                    modifier = Modifier.testTag("adb_pairing_discover_button")
                ) {
                    Text(
                        text = if (discovering) {
                            tr(lang, "بيدوّر…", "Searching…")
                        } else {
                            tr(lang, "اكتشف المنافذ تلقائيًا", "Find the ports automatically")
                        },
                        color = glass.subtleText,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Button(
                    onClick = {
                        onPair(host, pairingPort.toIntOrNull() ?: 0, connectPort.toIntOrNull() ?: 0, code)
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    ),
                    shape = RoundedCornerShape(tokens.radius(14.dp)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("adb_pair_button")
                ) {
                    Text(
                        text = if (busy) tr(lang, "بيقرن…", "Pairing…") else tr(lang, "إقران", "Pair"),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                TextButton(
                    onClick = { startNotificationPairing() },
                    enabled = !busy,
                    modifier = Modifier.testTag("adb_notification_pair_button")
                ) {
                    Text(
                        text = tr(
                            lang,
                            "أو اكتب الكود من الإشعار (من غير ما تخرج من البوب-أب)",
                            "Or type the code in the notification (without leaving the dialog)"
                        ),
                        color = MaterialTheme.colorScheme.onSurface,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                if (paired) {
                    TextButton(onClick = onGrant, modifier = Modifier.testTag("adb_grant_button")) {
                        Text(
                            text = tr(lang, "منح أمان صلاحية تشغيل التصحيح بعد الريستارت", "Let Aman re-enable debugging after a reboot"),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        LiquidGlassCard(cornerRadius = 24.dp, accentTint = accent, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = when (status.state) {
                        AdbLinkState.PAIRED -> tr(lang, "مقرون ✓", "Paired ✓")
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
            }
        }
    }
}
