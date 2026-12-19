package com.example.ui.screens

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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.example.adb.AdbLinkState
import com.example.adb.AdbStatus
import com.example.model.AppLanguage
import com.example.ui.components.LiquidGlassCard
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.theme.JetBrainsMonoFamily
import com.example.ui.theme.LocalAmanDirection
import com.example.ui.theme.LocalLiquidGlass

/**
 * One-time pairing with the phone's own Wireless debugging.
 *
 * The user opens Settings → Developer options → Wireless debugging, taps
 * "Pair device with pairing code" and types the six digits plus the two ports here. After
 * that Aman holds its own ADB key and no helper app is needed again.
 */
@Composable
fun AdbPairingScreen(
    status: AdbStatus,
    busy: Boolean,
    message: String,
    onPair: (pairingPort: Int, connectPort: Int, code: String) -> Unit,
    onGrant: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val glass = LocalLiquidGlass.current
    val tokens = LocalAmanDirection.current

    var pairingPort by remember { mutableStateOf(if (status.pairingPort > 0) status.pairingPort.toString() else "") }
    var connectPort by remember { mutableStateOf(if (status.connectPort > 0) status.connectPort.toString() else "") }
    var code by remember { mutableStateOf("") }
    // A failed attempt means the ports could not be discovered, so open them straight away
    // instead of making the user hunt for the toggle.
    var showAdvanced by remember(status.state) { mutableStateOf(status.state == AdbLinkState.ERROR) }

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
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = tr(
                        lang,
                        "أندرويد مش بيسمح لأي تطبيق يسمع صوت الطرف الآخر. الإقران مرة واحدة بس، وبعدها أمان بيدخل بنفسه على الجهاز من غير أي تطبيق مساعد.",
                        "Android does not let an app hear the other party. Pair once, then Aman gets in by itself with no helper app."
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = glass.subtleText
                )
                Text(
                    text = tr(
                        lang,
                        "١) الإعدادات ← خيارات المطوّر ← تصحيح الأخطاء اللاسلكي (شغّله والواي فاي متصل)\n٢) اضغط «إقران الجهاز بكود إقران»\n٣) اكتب الـ6 أرقام هنا بس — أمان بيلاقي المنافذ لوحده",
                        "1) Settings → Developer options → Wireless debugging (on, with Wi-Fi connected)\n2) Tap Pair device with pairing code\n3) Type the six digits here only — Aman finds the ports itself"
                    ),
                    style = MaterialTheme.typography.bodySmall,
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
                    enabled = !paired && !busy,
                    textStyle = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFamily),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Next),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("adb_pairing_code_field")
                )
                if (showAdvanced) {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = pairingPort,
                            onValueChange = { input -> pairingPort = input.filter { it.isDigit() }.take(5) },
                            label = { Text(tr(lang, "منفذ الإقران", "Pairing port")) },
                            singleLine = true,
                            enabled = !paired && !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Next),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("adb_pairing_port_field")
                        )
                        OutlinedTextField(
                            value = connectPort,
                            onValueChange = { input -> connectPort = input.filter { it.isDigit() }.take(5) },
                            label = { Text(tr(lang, "منفذ الاتصال", "Connect port")) },
                            singleLine = true,
                            enabled = !paired && !busy,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("adb_connect_port_field")
                        )
                    }
                    Spacer(Modifier.height(2.dp))
                }
                TextButton(
                    onClick = { showAdvanced = !showAdvanced },
                    modifier = Modifier.testTag("adb_pairing_advanced_toggle")
                ) {
                    Text(
                        text = if (showAdvanced) {
                            tr(lang, "إخفاء المنافذ اليدوية", "Hide manual ports")
                        } else {
                            tr(lang, "متقدم: إدخال المنافذ يدويًا", "Advanced: enter ports by hand")
                        },
                        color = glass.subtleText,
                        style = MaterialTheme.typography.labelMedium
                    )
                }
                Button(
                    onClick = {
                        onPair(pairingPort.toIntOrNull() ?: 0, connectPort.toIntOrNull() ?: 0, code)
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    ),
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(tokens.radius(14.dp)),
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
                if (paired) {
                    TextButton(
                        onClick = onGrant,
                        modifier = Modifier.testTag("adb_grant_button")
                    ) {
                        Text(
                            text = tr(lang, "منح أمان صلاحية تشغيل التصحيح بعد الريستارت", "Let Aman re-enable debugging after a reboot"),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        LiquidGlassCard(
            cornerRadius = 24.dp,
            accentTint = accent,
            modifier = Modifier.fillMaxWidth()
        ) {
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
                    Text(
                        text = status.detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.subtleText
                    )
                }
                if (message.isNotBlank()) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodySmall,
                        color = glass.subtleText
                    )
                }
            }
        }
    }
}
