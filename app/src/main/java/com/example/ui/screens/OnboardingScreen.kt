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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.theme.LocalAmanDirection

/**
 * First run: a calibration sheet, not a slideshow.
 *
 * The screen reads like an instrument face — a gauge, the three permissions the protection needs,
 * and a week of measured calls — with one green action at the bottom.
 */
@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val tokens = LocalAmanDirection.current
    val green = Color(0xFF1F6B4A)
    val paper = Color(0xFFF2EFE7)
    val ink = Color(0xFF14201B)
    val muted = Color(0xFF6E6A5E)
    val hairline = Color(0xFFD9D3C2)

    Column(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .background(paper)
            .padding(horizontal = 20.dp, vertical = 18.dp)
    ) {
        // Instrument header.
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "AMAN / 1.0",
                fontSize = 11.sp,
                letterSpacing = 1.6.sp,
                color = muted
            )
            Text(
                text = tr(lang, "ملف المعايرة   D / 04", "CALIBRATION   D / 04"),
                fontSize = 11.sp,
                letterSpacing = 1.2.sp,
                color = muted
            )
        }
        Spacer(Modifier.height(10.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(ink))
        Spacer(Modifier.height(18.dp))

        Text(
            text = tr(lang, "حماية معايرة.", "Measured protection."),
            fontSize = 34.sp,
            lineHeight = 42.sp,
            fontWeight = FontWeight.Black,
            color = ink
        )

        Spacer(Modifier.height(18.dp))

        // Gauge card.
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFFFAF8F2), RoundedCornerShape(6.dp))
                .padding(vertical = 18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(contentAlignment = Alignment.Center) {
                Canvas(modifier = Modifier.size(width = 200.dp, height = 110.dp)) {
                    val stroke = 10f
                    val arcSize = Size(size.width - stroke, size.height * 2 - stroke)
                    drawArc(
                        color = Color(0xFFE3DDCC),
                        startAngle = 180f,
                        sweepAngle = 180f,
                        useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    drawArc(
                        color = green,
                        startAngle = 180f,
                        sweepAngle = 180f * 0.96f,
                        useCenter = false,
                        topLeft = Offset(stroke / 2, stroke / 2),
                        size = arcSize,
                        style = Stroke(width = stroke, cap = StrokeCap.Round)
                    )
                    // Needle.
                    val cx = size.width / 2f
                    val cy = size.height - stroke / 2
                    val angle = Math.toRadians((180f + 180f * 0.96f).toDouble())
                    drawLine(
                        color = Color(0xFF9E3B2C),
                        start = Offset(cx, cy),
                        end = Offset(
                            cx + (cx - stroke) * Math.cos(angle).toFloat(),
                            cy + (cy - stroke) * Math.sin(angle).toFloat()
                        ),
                        strokeWidth = 4f
                    )
                }
            }
            Text(
                text = "96",
                fontSize = 44.sp,
                fontWeight = FontWeight.Black,
                color = ink
            )
            Text(
                text = tr(lang, "درجة الحماية", "Protection score"),
                fontSize = 12.sp,
                color = muted
            )
        }

        Spacer(Modifier.height(14.dp))

        // The three things the protection needs, read as a checklist.
        Column(modifier = Modifier.fillMaxWidth()) {
            OnboardingCheckRow(tr(lang, "الميكروفون", "Microphone"), hairline, ink, muted)
            OnboardingCheckRow(tr(lang, "بصمة الصوت", "Voiceprint"), hairline, ink, muted)
            OnboardingCheckRow(tr(lang, "أدوات المكالمات", "Call tools"), hairline, ink, muted)
        }

        Spacer(Modifier.height(18.dp))

        Text(
            text = tr(lang, "آخر 7 أيام — مكالمات مفحوصة", "LAST 7 DAYS — CALLS CHECKED"),
            fontSize = 10.5.sp,
            letterSpacing = 1.2.sp,
            color = muted
        )
        Spacer(Modifier.height(8.dp))
        Row(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            listOf(0.35f, 0.5f, 0.42f, 0.72f, 0.6f, 0.95f, 0.55f).forEach { level ->
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .height((56 * level).dp)
                        .background(green, RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                )
            }
        }

        Spacer(Modifier.weight(1f))

        Button(
            onClick = onFinish,
            colors = ButtonDefaults.buttonColors(containerColor = green, contentColor = paper),
            shape = RoundedCornerShape(4.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(54.dp)
                .testTag("onboarding_start")
        ) {
            Text(
                text = tr(lang, "ابدأ المعايرة", "Start calibration"),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(10.dp))
        Text(
            text = tr(lang, "MODEL 1.7 · ON-DEVICE", "MODEL 1.7 · ON-DEVICE"),
            fontSize = 10.sp,
            letterSpacing = 1.4.sp,
            color = muted,
            modifier = Modifier.align(Alignment.CenterHorizontally)
        )
    }
}

@Composable
private fun OnboardingCheckRow(
    label: String,
    hairline: Color,
    ink: Color,
    muted: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(42.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .background(Color(0xFF1F6B4A), RoundedCornerShape(2.dp)),
            contentAlignment = Alignment.Center
        ) {
            Text("✓", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(10.dp))
        Text(label, fontSize = 14.sp, color = ink, modifier = Modifier.weight(1f))
        Box(Modifier.width(60.dp).height(1.dp).background(hairline))
    }
}
