package com.example.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.PhoneVerifier
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr

/**
 * One-time sign up, laid out like an identity sheet: the three facts in cells, what happens after
 * signing in, then one action.
 */
@Composable
fun SignUpScreen(
    busy: Boolean,
    error: String?,
    onSubmit: (phone: String, name: String, kind: String, age: Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val green = Color(0xFF1F6B4A)
    val paper = Color(0xFFF2EFE7)
    val ink = Color(0xFF14201B)
    val muted = Color(0xFF6E6A5E)
    val hairline = Color(0xFFD9D3C2)
    val cell = Color(0xFFFAF8F2)

    var phone by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var age by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("personal") }
    var localError by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    var verificationId by remember { mutableStateOf<String?>(null) }
    var code by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<Pair<String, String>?>(null) }
    var sendFailed by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .background(paper)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("AMAN / 1.0", fontSize = 11.sp, letterSpacing = 1.6.sp, color = muted)
            Text(
                tr(lang, "تسجيل الدخول   C / 03", "SIGN IN   C / 03"),
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                color = muted
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(ink))
        Spacer(Modifier.height(18.dp))

        Text(
            text = tr(lang, "بياناتك.", "Your details."),
            fontSize = 34.sp,
            lineHeight = 42.sp,
            fontWeight = FontWeight.Black,
            color = ink
        )
        Spacer(Modifier.height(16.dp))

        SignUpCell(
            label = tr(lang, "رقم الموبايل", "PHONE"),
            value = phone,
            placeholder = "+20 100 873 4756",
            keyboard = KeyboardType.Phone,
            filter = { it.filter { c -> c.isDigit() || c == '+' }.take(15) },
            onChange = { phone = it },
            tag = "signup_phone",
            cell = cell,
            hairline = hairline,
            ink = ink,
            muted = muted
        )
        Spacer(Modifier.height(8.dp))
        SignUpCell(
            label = tr(lang, "الاسم", "NAME"),
            value = name,
            placeholder = tr(lang, "اسمك", "Your name"),
            keyboard = KeyboardType.Text,
            filter = { it.take(40) },
            onChange = { name = it },
            tag = "signup_name",
            cell = cell,
            hairline = hairline,
            ink = ink,
            muted = muted
        )
        Spacer(Modifier.height(8.dp))
        SignUpCell(
            label = tr(lang, "السن", "AGE"),
            value = age,
            placeholder = "22",
            keyboard = KeyboardType.Number,
            filter = { it.filter { c -> c.isDigit() }.take(3) },
            onChange = { age = it },
            tag = "signup_age",
            cell = cell,
            hairline = hairline,
            ink = ink,
            muted = muted
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cell, RoundedCornerShape(4.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(tr(lang, "الدولة", "COUNTRY"), fontSize = 11.sp, letterSpacing = 1.2.sp, color = muted)
            Text(tr(lang, "مصر", "Egypt"), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = ink)
        }
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cell, RoundedCornerShape(4.dp))
                .padding(horizontal = 14.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(tr(lang, "نوع الحساب", "ACCOUNT"), fontSize = 11.sp, letterSpacing = 1.2.sp, color = muted)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("personal" to tr(lang, "شخصي", "Personal"), "business" to tr(lang, "شركة", "Business"))
                    .forEach { (key, label) ->
                        Box(
                            modifier = Modifier
                                .background(
                                    if (kind == key) green else Color.Transparent,
                                    RoundedCornerShape(3.dp)
                                )
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                .testTag("signup_kind_$key")
                        ) {
                            Text(
                                label,
                                fontSize = 12.sp,
                                color = if (kind == key) paper else ink,
                                fontWeight = if (kind == key) FontWeight.Bold else FontWeight.Normal
                            )
                        }
                    }
            }
        }

        Spacer(Modifier.height(20.dp))
        Text(
            tr(lang, "بعد الدخول", "AFTER SIGNING IN"),
            fontSize = 10.5.sp,
            letterSpacing = 1.2.sp,
            color = muted
        )
        Spacer(Modifier.height(6.dp))
        AfterRow("1", tr(lang, "تسجيل بصمة الصوت", "Record your voiceprint"), "30s", hairline, ink, muted)
        AfterRow("2", tr(lang, "ربط أفراد العيلة", "Link family members"), "3", hairline, ink, muted)
        AfterRow("3", tr(lang, "تشغيل الحماية", "Turn protection on"), "ON", hairline, ink, muted)

        val currentVerification = verificationId
        if (currentVerification != null) {
            Spacer(Modifier.height(14.dp))
            Text(
                tr(lang, "كتب الكود اللي وصلك في رسالة", "Enter the code from the SMS"),
                fontSize = 13.sp,
                color = ink
            )
            Spacer(Modifier.height(6.dp))
            SignUpCell(
                label = tr(lang, "كود التحقق", "CODE"),
                value = code,
                placeholder = "123456",
                keyboard = KeyboardType.NumberPassword,
                filter = { it.filter { c -> c.isDigit() }.take(6) },
                onChange = { code = it },
                tag = "signup_code",
                cell = cell,
                hairline = hairline,
                ink = ink,
                muted = muted
            )
        }

        val shownError = localError ?: error
        if (shownError != null) {
            Spacer(Modifier.height(10.dp))
            Text(shownError, fontSize = 12.5.sp, color = Color(0xFF9E3B2C))
        }
        if (sendFailed) {
            val target = pending
            if (target != null) {
                androidx.compose.material3.TextButton(
                    onClick = {
                        val ageValue = age.toIntOrNull() ?: 0
                        onSubmit(target.first, name.trim(), kind, ageValue)
                    },
                    modifier = Modifier.testTag("signup_skip_verification")
                ) {
                    Text(
                        tr(lang, "كمّل من غير تحقق دلوقتي", "Continue without verifying now"),
                        fontSize = 13.sp,
                        color = green
                    )
                }
            }
        }

        Spacer(Modifier.height(20.dp))
        Button(
            onClick = {
                val cleaned = phone.trim()
                val ageValue = age.toIntOrNull()
                when {
                    cleaned.length < 8 -> localError = "اكتب رقم موبايل صحيح"
                    name.isBlank() -> localError = "اكتب اسمك"
                    ageValue == null || ageValue !in 7..120 -> localError = "اكتب سنك بالأرقام"
                    currentVerification != null -> {
                        val target = pending
                        if (target == null) {
                            localError = "جرّب تاني"
                        } else {
                            PhoneVerifier.confirmCode(
                                verificationId = currentVerification,
                                code = code.trim(),
                                onDone = { onSubmit(target.first, name.trim(), kind, ageValue) },
                                onError = { message -> localError = message }
                            )
                        }
                    }
                    else -> {
                        localError = null
                        val international = normalizeEgyptianNumber(cleaned)
                        pending = cleaned to international
                        val activity = context as? android.app.Activity
                        if (activity != null && PhoneVerifier.isAvailable) {
                            PhoneVerifier.sendCode(
                                activity = activity,
                                phone = international,
                                onCodeSent = { id -> verificationId = id; sendFailed = false },
                                onAutoVerified = { onSubmit(cleaned, name.trim(), kind, ageValue) },
                                onError = { message -> localError = message; sendFailed = true }
                            )
                        } else {
                            onSubmit(cleaned, name.trim(), kind, ageValue)
                        }
                    }
                }
            },
            enabled = !busy,
            colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = paper),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag(if (currentVerification != null) "signup_confirm_code" else "signup_submit")
        ) {
            Text(
                text = when {
                    busy -> tr(lang, "بيتم التسجيل…", "Signing up…")
                    currentVerification != null -> tr(lang, "أكّد الكود", "Confirm code")
                    else -> tr(lang, "تسجيل الدخول", "Sign in")
                },
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = tr(lang, "التحليل على الجهاز · بدون سحابة", "ANALYSIS ON DEVICE · NO CLOUD"),
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
            color = muted,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun SignUpCell(
    label: String,
    value: String,
    placeholder: String,
    keyboard: KeyboardType,
    filter: (String) -> String,
    onChange: (String) -> Unit,
    tag: String,
    cell: Color,
    hairline: Color,
    ink: Color,
    muted: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(cell, RoundedCornerShape(4.dp))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 11.sp, letterSpacing = 1.2.sp, color = muted, modifier = Modifier.width(96.dp))
        androidx.compose.foundation.text.BasicTextField(
            value = value,
            onValueChange = { onChange(filter(it)) },
            singleLine = true,
            textStyle = TextStyle(
                color = ink,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.End
            ),
            keyboardOptions = KeyboardOptions(keyboardType = keyboard),
            modifier = Modifier.weight(1f).testTag(tag),
            decorationBox = { inner ->
                Box(contentAlignment = Alignment.CenterEnd) {
                    if (value.isEmpty()) {
                        Text(placeholder, fontSize = 15.sp, color = hairline)
                    }
                    inner()
                }
            }
        )
    }
}

@Composable
private fun AfterRow(
    index: String,
    label: String,
    value: String,
    hairline: Color,
    ink: Color,
    muted: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(Color(0xFFFAF8F2), RoundedCornerShape(4.dp))
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(index, fontSize = 11.sp, color = muted, modifier = Modifier.width(18.dp))
        Text(label, fontSize = 13.sp, color = ink, modifier = Modifier.weight(1f))
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ink)
    }
    Spacer(Modifier.height(4.dp))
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
