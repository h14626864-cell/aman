package com.example.ui.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.model.AppLanguage
import com.example.ui.i18n.LocalAppLanguage
import com.example.ui.i18n.tr
import com.example.ui.theme.LocalAmanDirection

/**
 * First run, three pages, one idea per page.
 *
 * Paper look with the app's green: the gradient sits behind the artwork only, so the text
 * stays on plain paper and nothing glows.
 */
private data class OnboardPage(
    val titleAr: String,
    val titleEn: String,
    val bodyAr: String,
    val bodyEn: String
)

private val PAGES = listOf(
    OnboardPage(
        "أمان بيسمع معاك",
        "Aman listens with you",
        "أثناء المكالمة، أمان يحلل صوت الطرف التاني لحظيًا ويقولك لو الصوت مُصنَّع أو مش طبيعي.",
        "During a call, Aman analyses the other side's voice live and tells you if it sounds synthetic."
    ),
    OnboardPage(
        "كلام المكالمة بيتحول لنص",
        "The call becomes text",
        "كل الكلام بيتحول لنص على تليفونك نفسه، وأول ما كلمة حساسة زي «فيزا» أو «تحويل» تتقال، بيجيلك تنبيه فورًا.",
        "Speech is transcribed on your own phone. The moment a sensitive word like \"visa\" or \"transfer\" is said, you are alerted."
    ),
    OnboardPage(
        "عيلتك معاك",
        "Your family is with you",
        "لما رقم نصاب يتصل بواحد من عيلتك، كلهم بيوصلهم تحذير بالاسم والرقم والوقت.",
        "When a scam number calls one of your family, everyone gets a warning with the name, the number and the time."
    )
)

@Composable
fun OnboardingScreen(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val lang = LocalAppLanguage.current
    val tokens = LocalAmanDirection.current
    var page by remember { mutableIntStateOf(0) }
    val progress by animateFloatAsState(
        targetValue = (page + 1) / PAGES.size.toFloat(),
        animationSpec = tween(420),
        label = "onboarding-progress"
    )
    val current = PAGES[page]

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(tokens.background)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Artwork: paper card with a soft green wash and a simple line drawing.
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val w = size.width
                val h = size.height
                drawRect(
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color(0xFFE7F1E4),
                            Color(0xFFF2EFE7)
                        )
                    )
                )
                val ink = Color(0xFF1B6B3A)
                val center = Offset(w / 2f, h / 2f)
                when (page) {
                    0 -> {
                        // sound waves
                        repeat(3) { ring ->
                            drawCircle(
                                color = ink.copy(alpha = 0.75f - ring * 0.2f),
                                radius = w * (0.12f + ring * 0.09f),
                                center = center,
                                style = Stroke(width = 3f)
                            )
                        }
                        drawCircle(color = ink, radius = w * 0.07f, center = center)
                    }
                    1 -> {
                        // lines of text with a highlighted word
                        repeat(5) { line ->
                            val y = center.y - h * 0.16f + line * h * 0.07f
                            val width = if (line % 2 == 0) w * 0.5f else w * 0.38f
                            drawLine(
                                color = ink.copy(alpha = 0.55f),
                                start = Offset(center.x - w * 0.25f, y),
                                end = Offset(center.x - w * 0.25f + width, y),
                                strokeWidth = 6f
                            )
                        }
                        drawRect(
                            color = ink.copy(alpha = 0.16f),
                            topLeft = Offset(center.x - w * 0.02f, center.y + h * 0.07f),
                            size = androidx.compose.ui.geometry.Size(w * 0.22f, h * 0.05f)
                        )
                    }
                    else -> {
                        // three people
                        val r = w * 0.075f
                        listOf(-0.18f, 0f, 0.18f).forEachIndexed { index, offset ->
                            val c = Offset(center.x + w * offset, center.y + if (index == 1) -h * 0.04f else h * 0.02f)
                            drawCircle(color = ink, radius = r, center = c)
                            drawCircle(
                                color = ink.copy(alpha = 0.6f),
                                radius = r * 1.9f,
                                center = Offset(c.x, c.y + r * 2.4f),
                                style = Stroke(width = 5f)
                            )
                        }
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text(
                text = tr(lang, current.titleAr, current.titleEn),
                style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold),
                color = tokens.ink
            )
            Text(
                text = tr(lang, current.bodyAr, current.bodyEn),
                style = MaterialTheme.typography.bodyMedium,
                color = tokens.inkMuted
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Progress: three paper ticks, filled as you go.
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                repeat(PAGES.size) { index ->
                    Box(
                        modifier = Modifier
                            .weight(if (index == page) 2f else 1f)
                            .height(4.dp)
                            .background(
                                color = if (index <= page) tokens.accent else tokens.hairline,
                                shape = RoundedCornerShape(0.dp)
                            )
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.testTag("onboarding_skip")
                ) {
                    Text(tr(lang, "تخطي", "Skip"), color = tokens.inkMuted)
                }
                Button(
                    onClick = { if (page < PAGES.size - 1) page++ else onFinish() },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = tokens.accent,
                        contentColor = tokens.onAccent
                    ),
                    shape = RoundedCornerShape(tokens.radius(2.dp)),
                    modifier = Modifier
                        .height(52.dp)
                        .testTag("onboarding_next")
                ) {
                    Text(
                        text = if (page < PAGES.size - 1) {
                            tr(lang, "التالي", "Next")
                        } else {
                            tr(lang, "يلا نبدأ", "Start")
                        },
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}
