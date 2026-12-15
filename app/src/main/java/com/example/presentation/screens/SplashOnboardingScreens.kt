package com.example.presentation.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.EditNote
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.presentation.components.PastelScreenBackdrop
import com.example.ui.theme.LocalTxtPadColors
import kotlinx.coroutines.delay

@Composable
fun SplashScreen(
    onboardingCompleted: Boolean,
    onNavigateToOnboarding: () -> Unit,
    onNavigateToHome: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    val scale = remember { Animatable(0.84f) }

    LaunchedEffect(onboardingCompleted) {
        scale.animateTo(
            targetValue = 1f,
            animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing)
        )
        delay(550L)
        if (onboardingCompleted) {
            onNavigateToHome()
        } else {
            onNavigateToOnboarding()
        }
    }

    PastelScreenBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                modifier = Modifier.scale(scale.value)
            ) {
                Surface(
                    shape = RoundedCornerShape(30.dp),
                    color = colors.cardSurface,
                    shadowElevation = 10.dp,
                    border = BorderStroke(1.dp, colors.border),
                    modifier = Modifier.size(104.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Box(
                            modifier = Modifier
                                .size(68.dp)
                                .clip(RoundedCornerShape(20.dp))
                                .background(colors.accent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.EditNote,
                                contentDescription = "TxtPad Logo",
                                tint = Color.White,
                                modifier = Modifier.size(40.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "TxtPad",
                    style = MaterialTheme.typography.displaySmall,
                    color = colors.primaryText
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "Notepad & Editor TXT",
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.secondaryText
                )
            }
        }
    }
}

private data class OnboardingPage(
    val title: String,
    val description: String,
    val badge: String,
    val icon: ImageVector,
    val pastelColorKey: Int
)

@Composable
fun OnboardingScreen(
    onFinish: () -> Unit
) {
    val colors = LocalTxtPadColors.current
    var step by remember { mutableIntStateOf(0) }

    val pages = listOf(
        OnboardingPage(
            title = "Real .TXT Files Everywhere",
            description = "Create, edit, and save genuine plain-text files directly to your Android storage using Storage Access Framework so they appear in Files.",
            badge = "Storage Access Framework",
            icon = Icons.Filled.FolderOpen,
            pastelColorKey = 0
        ),
        OnboardingPage(
            title = "Effortless Offline Autosave",
            description = "Every keystroke is buffered locally and automatically synced to your linked .txt file in under a second—zero cloud accounts required.",
            badge = "Zero Data Loss",
            icon = Icons.Filled.EditNote,
            pastelColorKey = 1
        ),
        OnboardingPage(
            title = "AES-GCM Encrypted Text Lock",
            description = "Protect sensitive notes inside TxtPad with Android Keystore AES-256-GCM encryption, PIN verification, and biometric unlock.",
            badge = "Private & Encrypted",
            icon = Icons.Filled.Lock,
            pastelColorKey = 2
        )
    )

    PastelScreenBackdrop {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.statusBars)
                .windowInsetsPadding(WindowInsets.navigationBars)
                .padding(20.dp),
            contentAlignment = Alignment.Center
        ) {
            Surface(
                modifier = Modifier
                    .widthIn(max = 520.dp)
                    .fillMaxWidth(),
                shape = RoundedCornerShape(30.dp),
                color = colors.cardSurface,
                border = BorderStroke(1.dp, colors.border),
                shadowElevation = 6.dp
            ) {
                Column(
                    modifier = Modifier.padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "TxtPad",
                            style = MaterialTheme.typography.titleMedium,
                            color = colors.accent,
                            fontWeight = FontWeight.ExtraBold
                        )
                        Surface(
                            onClick = onFinish,
                            shape = CircleShape,
                            color = colors.inactiveSurface,
                            border = BorderStroke(1.dp, colors.border),
                            modifier = Modifier.testTag("onboarding_skip_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = "Skip",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = colors.primaryText
                                )
                                Spacer(Modifier.width(4.dp))
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                    contentDescription = "Skip onboarding",
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(14.dp)
                                )
                            }
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    AnimatedContent(targetState = step, label = "onboarding_page") { idx ->
                        val page = pages[idx]
                        val tileColor = when (page.pastelColorKey) {
                            0 -> colors.blueCard
                            1 -> colors.yellowCard
                            else -> colors.purpleCard
                        }
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(196.dp)
                                    .clip(RoundedCornerShape(24.dp))
                                    .background(tileColor),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.cardSurface,
                                        shadowElevation = 4.dp,
                                        modifier = Modifier.size(76.dp)
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Icon(
                                                imageVector = page.icon,
                                                contentDescription = null,
                                                tint = colors.primaryText,
                                                modifier = Modifier.size(36.dp)
                                            )
                                        }
                                    }
                                    Spacer(Modifier.height(14.dp))
                                    Surface(
                                        shape = CircleShape,
                                        color = colors.cardSurface.copy(alpha = 0.88f)
                                    ) {
                                        Text(
                                            text = page.badge,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = colors.primaryText,
                                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(24.dp))
                            Text(
                                text = page.title,
                                style = MaterialTheme.typography.headlineMedium,
                                color = colors.primaryText,
                                textAlign = TextAlign.Center
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                text = page.description,
                                style = MaterialTheme.typography.bodyLarge,
                                color = colors.secondaryText,
                                textAlign = TextAlign.Center
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        pages.indices.forEach { idx ->
                            Box(
                                modifier = Modifier
                                    .height(8.dp)
                                    .width(if (idx == step) 24.dp else 8.dp)
                                    .clip(CircleShape)
                                    .background(if (idx == step) colors.accent else colors.border)
                            )
                        }
                    }

                    Spacer(Modifier.height(24.dp))

                    Button(
                        onClick = {
                            if (step < pages.lastIndex) step++ else onFinish()
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(54.dp)
                            .testTag("onboarding_next_button"),
                        shape = RoundedCornerShape(18.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = colors.accent)
                    ) {
                        Text(
                            text = if (step < pages.lastIndex) "Continue" else "Start Writing",
                            style = MaterialTheme.typography.labelLarge,
                            color = Color.White
                        )
                    }
                }
            }
        }
    }
}
