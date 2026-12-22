package com.example.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.model.LiveCallUiState
import com.example.model.RiskLevel
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr

/**
 * The live call, laid out like an instrument reading: waveform with a frequency ruler, one stamped
 * verdict ring, the sensitive words that fired, then the two decisions.
 */
@Composable
fun ActiveCallScreen(
    state: LiveCallUiState,
    familySafeWord: String,
    liveNotesEnabled: Boolean,
    onToggleSpeaker: () -> Unit,
    onEndAndSave: () -> Unit,
    onCallBackSavedNumber: () -> Unit,
    onMinimize: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val green = Color(0xFF1F6B4A)
    val paper = Color(0xFFF2EFE7)
    val ink = Color(0xFF14201B)
    val muted = Color(0xFF6E6A5E)
    val danger = Color(0xFF9E3B2C)
    val cell = Color(0xFFFAF8F2)

    val risky = state.riskLevel == RiskLevel.SUSPICIOUS || state.riskLevel == RiskLevel.DANGER
    val ringColor = if (risky) danger else green
    val minutes = state.elapsedSec / 60
    val seconds = state.elapsedSec % 60

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .background(paper)
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text("AMAN / 1.0", fontSize = 11.sp, letterSpacing = 1.6.sp, color = muted)
            Text(
                String.format(java.util.Locale.US, tr(lang, "مباشر %02d:%02d", "LIVE %02d:%02d"), minutes, seconds),
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                color = muted
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(ink))
        Spacer(Modifier.height(14.dp))

        Text(
            text = state.contactName.ifBlank { state.phoneNumber.ifBlank { tr(lang, "مكالمة", "Call") } },
            fontSize = 30.sp,
            lineHeight = 36.sp,
            fontWeight = FontWeight.Black,
            color = ink
        )
        Text(
            text = state.phoneNumber,
            fontSize = 13.sp,
            color = muted
        )

        Spacer(Modifier.height(14.dp))

        // Waveform with a frequency ruler, drawn from the live amplitudes.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(cell, RoundedCornerShape(4.dp))
                .padding(12.dp)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0", fontSize = 9.sp, color = muted)
                Text("2k", fontSize = 9.sp, color = muted)
                Text("4k", fontSize = 9.sp, color = muted)
            }
            Canvas(modifier = Modifier.fillMaxWidth().height(86.dp)) {
                val values = state.liveAmplitudes.ifEmpty { List(28) { 0.08f } }
                val stepX = size.width / (values.size - 1).coerceAtLeast(1)
                val mid = size.height / 2f
                val path = Path()
                values.forEachIndexed { index, amplitude ->
                    val x = stepX * index
                    val y = mid - (amplitude.coerceIn(0f, 1f) * (size.height / 2f - 4f)) *
                        if (index % 2 == 0) 1f else -1f
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawLine(
                    color = Color(0xFFD9D3C2),
                    start = Offset(0f, mid),
                    end = Offset(size.width, mid),
                    strokeWidth = 1f
                )
                drawPath(path, color = if (risky) danger else green, style = Stroke(width = 3f))
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("0.0s", fontSize = 9.sp, color = muted)
                Text("4.0s", fontSize = 9.sp, color = muted)
            }
        }

        Spacer(Modifier.height(18.dp))

        // The verdict ring.
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(150.dp)) {
                    val stroke = 8f
                    drawCircle(
                        color = Color(0xFFE3DDCC),
                        radius = size.minDimension / 2f - stroke / 2f,
                        style = Stroke(width = stroke)
                    )
                    val sweep = (state.confidencePercent.coerceIn(0, 100)) * 3.6f
                    drawArc(
                        color = ringColor,
                        startAngle = -90f,
                        sweepAngle = sweep,
                        useCenter = false,
                        style = Stroke(width = stroke)
                    )
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = "${state.confidencePercent}%",
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Black,
                        color = ink
                    )
                    Text(
                        text = when {
                            state.riskLevel == RiskLevel.LISTENING -> tr(lang, "بيحلّل", "Listening")
                            risky -> tr(lang, "خطر", "Risk")
                            else -> tr(lang, "صوت مطمئن", "Sounds safe")
                        },
                        fontSize = 11.sp,
                        color = muted
                    )
                }
            }
        }

        Spacer(Modifier.height(14.dp))

        // Sensitive words that fired.
        val keyword = state.keywordHit
        val banner = state.warningBannerAr
        if (keyword != null || banner != null) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(danger, RoundedCornerShape(3.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    tr(lang, "كلمات حساسة", "Sensitive words"),
                    fontSize = 12.sp,
                    color = paper,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = keyword ?: banner ?: "",
                    fontSize = 12.sp,
                    color = paper
                )
            }
        } else {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(cell, RoundedCornerShape(3.dp))
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(tr(lang, "كلمات حساسة", "Sensitive words"), fontSize = 12.sp, color = muted)
                Text(tr(lang, "مفيش", "None"), fontSize = 12.sp, color = muted)
            }
        }

        Spacer(Modifier.height(10.dp))

        // Model footer in cells.
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(cell, RoundedCornerShape(3.dp))
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            ModelCell(tr(lang, "الموديل", "MODEL"), state.activeAntiSpoofEngine, muted, ink)
            ModelCell(tr(lang, "التطابق", "MATCH"), "${state.confidencePercent}%", muted, ink)
            ModelCell(tr(lang, "المدة", "TIME"), "${state.elapsedSec}s", muted, ink)
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = onToggleSpeaker,
            colors = ButtonDefaults.buttonColors(
                containerColor = if (state.isSpeakerOn) green else Color(0xFFE7E2D2),
                contentColor = if (state.isSpeakerOn) paper else ink
            ),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
                .testTag("call_speaker")
        ) {
            Text(
                text = if (state.isSpeakerOn) {
                    tr(lang, "مكبر الصوت شغال", "Speaker on")
                } else {
                    tr(lang, "مكبر الصوت", "Speaker")
                },
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onEndAndSave,
            colors = ButtonDefaults.buttonColors(containerColor = danger, contentColor = paper),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("call_end")
        ) {
            Text(
                text = tr(lang, "إنهاء المكالمة", "End the call"),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center
        ) {
            TextButton(onClick = onMinimize) {
                Text(tr(lang, "تصغير", "Minimize"), fontSize = 12.sp, color = muted)
            }
            TextButton(onClick = onCallBackSavedNumber) {
                Text(tr(lang, "اتصل تاني", "Call back"), fontSize = 12.sp, color = muted)
            }
        }
    }
}

@Composable
private fun ModelCell(label: String, value: String, muted: Color, ink: Color) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, fontSize = 9.sp, letterSpacing = 1.sp, color = muted)
        Text(value, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = ink)
    }
}
