package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.data.PhoneVerifier
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.theme.LocalAmanDirection

/** One-time sign up: number, name, whether the account is personal or business, and age. */
@Composable
fun SignUpScreen(
    busy: Boolean,
    error: String?,
    onSubmit: (phone: String, name: String, kind: String, age: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val tokens = LocalAmanDirection.current
    var phone by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var age by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("personal") }
    var localError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var verificationId by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.background)
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = tr(lang, "سجّل مرة واحدة", "Sign up once"),
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
            color = tokens.ink
        )
        Text(
            text = tr(
                lang,
                "رقمك واسمك بس، عشان لما حد من البرنامج يتصل بيك يظهر اسمك عنده.",
                "Just your number and your name, so people on Aman see who is calling."
            ),
            style = MaterialTheme.typography.bodyMedium,
            color = tokens.inkMuted
        )

        OutlinedTextField(
            value = phone,
            onValueChange = { phone = it.filter { c -> c.isDigit() || c == '+' }.take(15) },
            label = { Text(tr(lang, "رقم الموبايل", "Phone number")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth().testTag("signup_phone")
        )
        OutlinedTextField(
            value = name,
            onValueChange = { name = it.take(40) },
            label = { Text(tr(lang, "الاسم", "Name")) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("signup_name")
        )
        OutlinedTextField(
            value = age,
            onValueChange = { age = it.filter { c -> c.isDigit() }.take(3) },
            label = { Text(tr(lang, "السن", "Age")) },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth().testTag("signup_age")
        )

        Text(
            text = tr(lang, "نوع الحساب", "Account type"),
            style = MaterialTheme.typography.titleSmall,
            color = tokens.ink
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("personal" to tr(lang, "شخصي", "Personal"), "business" to tr(lang, "شركة/محل", "Business"))
                .forEach { (key, label) ->
                    Button(
                        onClick = { kind = key },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (kind == key) tokens.accent else tokens.surfaceInset,
                            contentColor = if (kind == key) tokens.onAccent else tokens.ink
                        ),
                        shape = RoundedCornerShape(tokens.radius(2.dp)),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("signup_kind_$key")
                    ) {
                        Text(label, style = MaterialTheme.typography.labelLarge)
                    }
                }
        }

        val shownError = localError ?: error
        if (shownError != null) {
            Text(
                text = shownError,
                style = MaterialTheme.typography.bodySmall,
                color = tokens.danger
            )
        }

        val currentVerification = verificationId
        if (currentVerification != null) {
            Text(
                text = tr(lang, "كتب الكود اللي وصلك في رسالة", "Enter the code from the SMS"),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.ink
            )
            OutlinedTextField(
                value = code,
                onValueChange = { code = it.filter { c -> c.isDigit() }.take(6) },
                label = { Text(tr(lang, "كود التحقق", "Verification code")) },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                modifier = Modifier.fillMaxWidth().testTag("signup_code")
            )
            Button(
                onClick = {
                    val target = pending ?: return@Button
                    val ageValue = target.first.let { _ -> age.toIntOrNull() } ?: return@Button
                    PhoneVerifier.confirmCode(
                        verificationId = currentVerification,
                        code = code.trim(),
                        onDone = { onSubmit(target.first, name.trim(), kind, ageValue) },
                        onError = { message -> localError = message }
                    )
                },
                enabled = code.length >= 4,
                colors = ButtonDefaults.buttonColors(
                    containerColor = tokens.accent,
                    contentColor = tokens.onAccent
                ),
                shape = RoundedCornerShape(tokens.radius(2.dp)),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("signup_confirm_code")
            ) {
                Text(tr(lang, "أكّد الكود", "Confirm code"))
            }
        }

        Spacer(Modifier.height(4.dp))
        Button(
            onClick = {
                val cleaned = phone.trim()
                val ageValue = age.toIntOrNull()
                when {
                    cleaned.length < 8 -> localError = "اكتب رقم موبايل صحيح"
                    name.isBlank() -> localError = "اكتب اسمك"
                    ageValue == null || ageValue !in 7..120 -> localError = "اكتب سنك بالأرقام"
                    else -> {
                        localError = null
                        val international = normalizeEgyptianNumber(cleaned)
                        pending = cleaned to international
                        val activity = context as? android.app.Activity
                        if (activity != null && PhoneVerifier.isAvailable) {
                            PhoneVerifier.sendCode(
                                activity = activity,
                                phone = international,
                                onCodeSent = { id -> verificationId = id },
                                onAutoVerified = { onSubmit(cleaned, name.trim(), kind, ageValue) },
                                onError = { message -> localError = message }
                            )
                        } else {
                            onSubmit(cleaned, name.trim(), kind, ageValue)
                        }
                    }
                }
            },
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(
                containerColor = tokens.accent,
                contentColor = tokens.onAccent
            ),
            shape = RoundedCornerShape(tokens.radius(2.dp)),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("signup_submit")
        ) {
            Text(
                text = if (busy) tr(lang, "بيتم التسجيل…", "Signing up…") else tr(lang, "دخول", "Continue"),
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
            )
        }
        Text(
            text = tr(
                lang,
                "بالتسجيل، رقمك واسمك بيظهروا للأعضاء اللي بيتصلوا بيك — مش لحد بره البرنامج.",
                "By signing up, your number and name are shown to Aman members who call you, and nobody else."
            ),
            style = MaterialTheme.typography.bodySmall,
            color = tokens.inkMuted
        )
    }
}

/** 01012345678 becomes +201012345678, the form Firebase expects. */
private fun normalizeEgyptianNumber(raw: String): String {
    val digits = raw.filter { it.isDigit() }
    return when {
        digits.startsWith("20") -> "+" + digits
        digits.startsWith("0") -> "+20" + digits.removePrefix("0")
        digits.length == 10 -> "+20" + digits
        else -> "+" + digits
    }
}
