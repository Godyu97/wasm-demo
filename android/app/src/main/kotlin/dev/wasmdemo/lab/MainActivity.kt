package dev.wasmdemo.lab

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.navigation.compose.*

enum class Experiment(
    val title: String,
    val tag: String,
    val description: String,
    val tint: Color,
) {
    PHOTO("图片压缩", "IMAGE", "调整画质与宽度，导出 JPEG", Color(0xFF8DEACE)),
    VIDEO("视频压缩", "VIDEO", "调整分辨率与码率，导出 MP4", Color(0xFF94C7FF)),
    PHYSICS("物理实验", "RAPIER", "改变重力，观察碰撞与爆炸", Color(0xFFFFDC72)),
    ARENA("魔法战场", "ARENA", "移动闪避，组合四种技能", Color(0xFFC6ACFF)),
    MOTO("摩托竞速", "MOTORUSH", "七条赛道，七位对手", Color(0xFFFF976E)),
}

private val ink = Color(0xFF201E29)
private val paper = Color(0xFFF8F7EF)
private val accent = Color(0xFFFF7042)

class MainActivity : ComponentActivity() {
    private val deepLinkRoomKey = mutableStateOf<String?>(null)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        extractRoomKeyFromUri(intent.dataString)?.let { deepLinkRoomKey.value = it }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        extractRoomKeyFromUri(intent?.dataString)?.let { deepLinkRoomKey.value = it }
        val preferences = getSharedPreferences("settings", MODE_PRIVATE)
        setContent {
            var appearance by remember { mutableIntStateOf(preferences.getInt("theme", 0)) }
            var sound by remember { mutableStateOf(preferences.getBoolean("sound", true)) }
            var tilt by remember { mutableStateOf(preferences.getBoolean("tilt", false)) }
            val dark = if (appearance == 0) isSystemInDarkTheme() else appearance == 2
            val nav = rememberNavController()
            val entry by nav.currentBackStackEntryAsState()
            val pendingRoom by deepLinkRoomKey
            LaunchedEffect(pendingRoom) {
                if (pendingRoom != null && nav.currentDestination?.route != Experiment.MOTO.name) {
                    nav.navigate(Experiment.MOTO.name)
                }
            }
            val immersive = entry?.destination?.route in listOf(
                Experiment.ARENA.name, Experiment.MOTO.name, Experiment.PHYSICS.name
            )
            LaunchedEffect(dark, immersive) {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark && !immersive
                    isAppearanceLightNavigationBars = !dark && !immersive
                }
            }
            val colors =
                if (dark)
                    darkColorScheme(
                        background = ink,
                        surface = Color(0xFF302E3A),
                        primary = Color(0xFF90EACD),
                    )
                else
                    lightColorScheme(
                        background = paper,
                        surface = Color(0xFFFFFEFA),
                        primary = Color(0xFF006855),
                        onBackground = ink,
                        onSurface = ink,
                    )
            // Safe single-step back pop prevents double-taps from popping "home" and showing a blank screen.
            fun goHome() {
                if (nav.currentBackStackEntry?.lifecycle?.currentState == Lifecycle.State.RESUMED &&
                    nav.previousBackStackEntry != null
                ) {
                    nav.popBackStack("home", inclusive = false)
                }
            }
            MaterialTheme(colorScheme = colors) {
                Surface(Modifier.fillMaxSize(), color = if (immersive) Color(0xFF090C19) else colors.background) {
                    NavHost(nav, "home") {
                        composable("home") {
                            Box(Modifier.fillMaxSize().safeDrawingPadding()) {
                                Home { route ->
                                    if (nav.currentDestination?.route == "home") nav.navigate(route)
                                }
                            }
                        }
                        composable("settings") {
                            Column(Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState())) {
                                Header("设置") { goHome() }
                                Text("外观", Modifier.padding(20.dp), fontWeight = FontWeight.Bold)
                                Row(
                                    Modifier.padding(horizontal = 20.dp),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    listOf("跟随系统", "浅色", "深色").forEachIndexed { i, label ->
                                        FilterChip(
                                            appearance == i,
                                            {
                                                appearance = i
                                                preferences.edit { putInt("theme", i) }
                                            },
                                            { Text(label) },
                                        )
                                    }
                                }
                                Toggle("游戏音效", sound) {
                                    sound = it
                                    preferences.edit { putBoolean("sound", it) }
                                }
                                Toggle("摩托竞速 · 倾斜转向", tilt) {
                                    tilt = it
                                    preferences.edit { putBoolean("tilt", it) }
                                }
                            }
                        }
                        Experiment.entries.forEach { experiment ->
                            composable(experiment.name) {
                                when (experiment) {
                                    Experiment.PHOTO,
                                    Experiment.VIDEO -> Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                                        Header(experiment.title) { goHome() }
                                        MediaScreen(experiment == Experiment.VIDEO)
                                    }
                                    else -> GameScreen(
                                        experiment,
                                        sound,
                                        tilt,
                                        onBack = { goHome() },
                                        initialRoomKey = if (experiment == Experiment.MOTO) pendingRoom else null,
                                        onConsumeRoomKey = { deepLinkRoomKey.value = null },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Toggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        Switch(checked, change)
    }
}

@Composable
private fun Header(title: String, back: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(52.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(back) { Text("‹ 返回", fontSize = 16.sp) }
        Text(title, fontSize = 19.sp, fontWeight = FontWeight.Black)
    }
}

@Composable
private fun Home(open: (String) -> Unit) {
    val line = MaterialTheme.colorScheme.onBackground
    Column(Modifier.fillMaxSize().padding(horizontal = 19.dp)) {
        Row(Modifier.fillMaxWidth().height(66.dp), verticalAlignment = Alignment.CenterVertically) {
            Image(
                painterResource(R.drawable.arcade),
                null,
                Modifier.size(34.dp).clip(RoundedCornerShape(9.dp)),
            )
            Text(
                "Rust Arcade",
                Modifier.padding(start = 10.dp).weight(1f),
                fontSize = 23.sp,
                fontWeight = FontWeight.Black,
            )
            TextButton({ open("settings") }) { Text("设置") }
        }
        HorizontalDivider(thickness = 2.dp, color = line)
        LazyVerticalGrid(
            columns = GridCells.Adaptive(305.dp),
            contentPadding = PaddingValues(top = 18.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(15.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text("选择实验", fontWeight = FontWeight.Black, fontSize = 30.sp)
                    Spacer(
                        Modifier.padding(start = 5.dp, bottom = 5.dp).size(8.dp).background(accent)
                    )
                }
            }
            itemsIndexed(Experiment.entries) { index, item ->
                val shape = RoundedCornerShape(16.dp)
                Surface(
                    onClick = { open(item.name) },
                    shape = shape,
                    border = BorderStroke(2.dp, line),
                    modifier =
                        Modifier.padding(end = 4.dp, bottom = 4.dp).drawBehind {
                            drawRoundRect(
                                line,
                                Offset(4.dp.toPx(), 4.dp.toPx()),
                                size,
                                androidx.compose.ui.geometry.CornerRadius(16.dp.toPx()),
                            )
                        },
                ) {
                    Row(
                        Modifier.height(IntrinsicSize.Min),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Art(item, Modifier.width(100.dp).fillMaxHeight())
                        VerticalDivider(thickness = 2.dp, color = line)
                        Column(Modifier.weight(1f).padding(horizontal = 13.dp, vertical = 13.dp)) {
                            Row {
                                Text(
                                    "0${index + 1} / ${item.tag}",
                                    Modifier.weight(1f),
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                Text("↗", fontWeight = FontWeight.Bold)
                            }
                            Text(item.title, fontSize = 21.sp, fontWeight = FontWeight.Black)
                            Text(item.description, fontSize = 13.sp, lineHeight = 19.sp)
                        }
                    }
                }
            }
        }
    }
}
