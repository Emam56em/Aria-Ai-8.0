package com.example.ui.screens

import android.app.ActivityManager
import android.content.Intent
import android.os.BatteryManager
import android.os.Environment
import android.os.StatFs
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryFull
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ChatBubble
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.example.R
import com.example.model.StudioToolTab
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Night = Color(0xFF030817)
private val Panel = Color(0xFF08152B)
private val Cyan = Color(0xFF12DFFF)
private val Violet = Color(0xFFB14CFF)
private val Mint = Color(0xFF23E7A4)
private val SoftWhite = Color(0xFFEAF7FF)

@Composable
fun DashboardScreen(
    onOpenChat: () -> Unit,
    onOpenMemory: () -> Unit,
    onOpenSettings: () -> Unit,
    onStartVoice: () -> Unit,
    onOpenCamera: () -> Unit,
    onOpenPhoneSettings: () -> Unit,
    onOpenStudioTab: (StudioToolTab) -> Unit = {}
) {
    val context = LocalContext.current
    val battery = remember {
        context.registerReceiver(null, android.content.IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    }
    val batteryLevel = remember {
        val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        if (level >= 0 && scale > 0) (level * 100 / scale) else null
    }
    val memory = remember {
        val manager = context.getSystemService(android.content.Context.ACTIVITY_SERVICE) as ActivityManager
        ActivityManager.MemoryInfo().also(manager::getMemoryInfo)
    }
    val ramUsedGb = remember {
        val total = memory.totalMem
        val used = (total - memory.availMem).coerceAtLeast(0L)
        String.format(Locale.US, "%.1f GB", used / 1_073_741_824.0)
    }
    val storage = remember {
        val stats = StatFs(Environment.getDataDirectory().path)
        val total = stats.totalBytes
        val free = stats.availableBytes
        String.format(Locale.US, "%.1f GB free", free / 1_000_000_000.0) to
            String.format(Locale.US, "%.0f GB", total / 1_000_000_000.0)
    }
    val clock = remember { SimpleDateFormat("h:mm", Locale.getDefault()).format(Date()) }
    val date = remember { SimpleDateFormat("EEE, d MMM yyyy", Locale.getDefault()).format(Date()) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    listOf(Color(0xFF020612), Night, Color(0xFF07142C))
                )
            )
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Text("ARIA AI 4.0", color = SoftWhite, fontSize = 25.sp, fontWeight = FontWeight.Black)
                Text("YOUR SMART AI COMPANION", color = Cyan, fontSize = 10.sp, letterSpacing = 2.sp)
            }
            Surface(
                shape = CircleShape,
                color = Panel,
                border = BorderStroke(1.dp, Cyan.copy(alpha = .7f)),
                modifier = Modifier.size(44.dp).clickable(onClick = onOpenSettings)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.Settings, contentDescription = "Settings", tint = Cyan)
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                Text(clock, color = SoftWhite, fontSize = 38.sp, fontWeight = FontWeight.Light)
                Text(date, color = Color(0xFF9EB7D5), fontSize = 13.sp)
                Text("LOCAL DEVICE TIME", color = Cyan, fontSize = 9.sp, letterSpacing = 1.5.sp)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("DEVICE OVERVIEW", color = Mint, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                Text("LOCAL DASHBOARD", color = Color(0xFF9EB7D5), fontSize = 10.sp)
            }
        }

        NeonPanel(glow = Violet, modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                AiOrb()
                Spacer(Modifier.height(8.dp))
                Text("HELLO ARIA", color = SoftWhite, fontSize = 21.sp, fontWeight = FontWeight.Bold)
                Text("“How can I help you today?”", color = Cyan, fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                NeonAction(
                    title = "START VOICE ASSISTANT",
                    icon = { Icon(Icons.Rounded.Mic, contentDescription = null, tint = Night) },
                    modifier = Modifier.fillMaxWidth(.78f),
                    onClick = onStartVoice
                )
            }
        }

        Text("ARIA INTELLIGENCE", color = Cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp)
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FeatureTile("AI Chat & Search", Icons.Rounded.ChatBubble, Cyan, Modifier.weight(1f), onOpenChat)
                FeatureTile("Live Voice & Translate", Icons.Rounded.Psychology, Violet, Modifier.weight(1f)) {
                    onOpenStudioTab(StudioToolTab.LIVE)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FeatureTile("Open Camera", Icons.Rounded.CameraAlt, Cyan, Modifier.weight(1f), onOpenCamera)
                FeatureTile("Voice Assistant", Icons.Rounded.Mic, Violet, Modifier.weight(1f), onStartVoice)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FeatureTile("Create & Edit Images", Icons.Rounded.AutoAwesome, Cyan, Modifier.weight(1f)) {
                    onOpenStudioTab(StudioToolTab.IMAGE)
                }
                FeatureTile("Docs & Audio", Icons.Rounded.Memory, Violet, Modifier.weight(1f)) {
                    onOpenStudioTab(StudioToolTab.DOCS_AUDIO)
                }
                FeatureTile("Decide & Search", Icons.Rounded.Apps, Mint, Modifier.weight(1f)) {
                    onOpenStudioTab(StudioToolTab.DECIDE_SEARCH)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                FeatureTile("Phone Settings", Icons.Rounded.PhoneAndroid, Mint, Modifier.weight(1f), onOpenPhoneSettings)
                FeatureTile("Memory", Icons.Rounded.Memory, Violet, Modifier.weight(1f), onOpenMemory)
            }
        }

        NeonPanel(glow = Cyan, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(9.dp).clip(CircleShape).background(Mint))
                    Spacer(Modifier.width(8.dp))
                    Text("SYSTEM STATUS", color = SoftWhite, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Spacer(Modifier.weight(1f))
                    Text("DEVICE SNAPSHOT", color = Mint, fontSize = 9.sp)
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceAround) {
                    StatusMetric("BATTERY", batteryLevel?.let { "$it%" } ?: "N/A", Icons.Rounded.BatteryFull, Mint)
                    StatusMetric("RAM USED", ramUsedGb, Icons.Rounded.Memory, Cyan)
                    StatusMetric("STORAGE", storage.first, Icons.Rounded.Storage, Violet)
                }
            }
        }

        NeonPanel(glow = Violet, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("FAVORITE APPLICATIONS", color = SoftWhite, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                val apps = listOf(
                    Triple("YouTube", "com.google.android.youtube", "▶"),
                    Triple("Chrome", "com.android.chrome", "◎"),
                    Triple("Play Store", "com.android.vending", "▷"),
                    Triple("Maps", "com.google.android.apps.maps", "⌖")
                )
                val installed = remember {
                    apps.filter { (_, packageName, _) ->
                        context.packageManager.getLaunchIntentForPackage(packageName) != null
                    }
                }
                if (installed.isEmpty()) {
                    Text("No supported favorite apps found on this device.", color = Color(0xFF9EB7D5), fontSize = 12.sp)
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        installed.forEach { (name, packageName, symbol) ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                                    .clickable {
                                        context.packageManager.getLaunchIntentForPackage(packageName)?.let(context::startActivity)
                                    }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(symbol, color = Cyan, fontSize = 25.sp, fontWeight = FontWeight.Bold)
                                Text(name, color = SoftWhite, fontSize = 10.sp, textAlign = TextAlign.Center)
                            }
                        }
                    }
                }
            }
        }

        Text(
            "ARIA AI 4.0  •  PRIVATE BY DESIGN",
            color = Color(0xFF6F89AA),
            fontSize = 9.sp,
            letterSpacing = 1.2.sp,
            modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp),
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun AiOrb() {
    val transition = rememberInfiniteTransition(label = "aria_orb")
    val pulse by transition.animateFloat(
        initialValue = .94f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
        label = "orb_pulse"
    )
    Box(Modifier.size(208.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val center = this.center
            val radius = size.minDimension * .42f * pulse
            drawCircle(
                brush = Brush.sweepGradient(listOf(Cyan, Violet, Cyan)),
                radius = radius,
                center = center,
                style = Stroke(width = 4.dp.toPx())
            )
            drawCircle(
                color = Cyan.copy(alpha = .24f),
                radius = radius * .82f,
                center = center,
                style = Stroke(width = 2.dp.toPx())
            )
            drawCircle(
                brush = Brush.radialGradient(listOf(Color(0xFF173B72), Color(0xFF080F27))),
                radius = radius * .72f,
                center = center
            )
            drawCircle(
                color = Violet.copy(alpha = .7f),
                radius = radius * .72f,
                center = center,
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Image(
                painter = painterResource(R.drawable.img_aria_avatar),
                contentDescription = "Aria assistant avatar",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(132.dp)
                    .clip(CircleShape)
                    .border(2.dp, Cyan.copy(alpha = .9f), CircleShape)
            )
            Text("NEURAL CORE", color = Cyan, fontSize = 9.sp, letterSpacing = 2.sp)
        }
    }
}

@Composable
private fun NeonPanel(
    glow: Color,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier.shadow(10.dp, RoundedCornerShape(22.dp), ambientColor = glow.copy(alpha = .22f), spotColor = glow.copy(alpha = .22f))
            .border(1.dp, Brush.linearGradient(listOf(glow, Cyan.copy(alpha = .4f), Violet.copy(alpha = .8f))), RoundedCornerShape(22.dp)),
        shape = RoundedCornerShape(22.dp),
        color = Panel.copy(alpha = .96f)
    ) {
        content()
    }
}

@Composable
private fun FeatureTile(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.height(94.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = Panel,
        border = BorderStroke(1.dp, tint.copy(alpha = .8f))
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(27.dp))
            Spacer(Modifier.height(6.dp))
            Text(title, color = SoftWhite, fontSize = 10.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, lineHeight = 12.sp)
        }
    }
}

@Composable
private fun NeonAction(
    title: String,
    icon: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.height(48.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(50.dp),
        color = Cyan,
        border = BorderStroke(1.dp, Color.White.copy(alpha = .7f))
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            icon()
            Spacer(Modifier.width(8.dp))
            Text(title, color = Night, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = .7.sp)
        }
    }
}

@Composable
private fun StatusMetric(
    label: String,
    value: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(21.dp))
        Text(value, color = SoftWhite, fontSize = 14.sp, fontWeight = FontWeight.Bold)
        Text(label, color = Color(0xFF9EB7D5), fontSize = 8.sp)
    }
}
