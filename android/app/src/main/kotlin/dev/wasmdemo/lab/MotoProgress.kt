package dev.wasmdemo.lab

import android.content.SharedPreferences
import androidx.core.content.edit
import java.nio.ByteBuffer
import java.util.Base64
import java.util.Locale
import kotlin.math.*

internal val circuits = listOf("太平洋海岸", "新九龙", "轨道尖塔", "富士山", "桂林漓江", "上海外滩", "布鲁克林大桥")
internal val circuitTags = listOf("NEON DUSK", "MEGAWAY", "CIRCUIT", "FIRST LIGHT", "JADE MIST", "AFTER DARK", "GOLDEN HOUR")
internal val circuitTraits = listOf(
    "2.57 km · 海岸落日", "3.20 km · 霓虹隧道", "3.80 km · 腾空飞跃",
    "3.45 km · 樱林折返爬坡", "3.05 km · 峰林连环 S 弯", "4.10 km · 滨江高速直道", "3.65 km · 飞越东河，桥头急弯",
)
internal val levels = listOf("街头", "职业", "极限")
internal val setups = listOf("均衡", "抓地", "冲刺")
internal val setupTips = listOf(
    "适合各种路况，转向和极速兼顾",
    "刹车更强，压弯更稳，极速略低",
    "直道更快，过弯需提前刹车",
)
internal val setupBars = listOf(
    floatArrayOf(0.75f, 0.75f, 0.75f), // 极速, 抓地, 制动
    floatArrayOf(0.62f, 0.96f, 0.94f),
    floatArrayOf(0.97f, 0.62f, 0.64f),
)
internal val weapons = listOf("拳击", "侧踢", "锁链", "球棒")
internal val weaponTips = listOf(
    "出拳快，适合贴身缠斗",
    "消耗较低，击退力强",
    "攻击范围最远，出手较慢",
    "单次伤害最高，能击退对手",
)
internal val items = listOf("空", "涡轮", "油污", "脉冲", "修复")
internal val paint = listOf(0xFCEE0A, 0xF23A38, 0x00BCCD, 0xE3E5F7, 0xAC51FE, 0x485363, 0xFF9C29, 0x16F2B3)
internal val neon = listOf(0x00F0FF, 0xFF2255, 0xFFAD25, 0xAD75FF, 0xACFF50, 0xFC42BF)
internal val neonCupTracks = listOf(0, 1, 2)
internal val worldTourTracks = listOf(3, 4, 5, 6)
internal val names = listOf("你", "Viper", "Blaze", "Nova", "Ghost", "Havoc", "Jinx", "Rook")
internal val targets = listOf(
    listOf(39, 45, 56), listOf(48, 55, 67), listOf(56, 62, 72),
    listOf(51, 59, 73), listOf(46, 54, 66), listOf(60, 69, 83), listOf(54, 62, 76),
)
internal fun medalIndex(track: Int, time: Float) =
    if (time > 0f) targets[track].indexOfFirst { time <= it } else -1

internal fun medal(track: Int, time: Float) =
    when (medalIndex(track, time)) {
        0 -> "金牌"
        1 -> "银牌"
        2 -> "铜牌"
        else -> "未获奖牌"
    }

internal fun raceTime(time: Float): String {
    if (time <= 0f) return "—"
    val ms = (time * 1000f).roundToInt()
    return String.format(Locale.ROOT, "%d:%02d.%03d", ms / 60000, ms / 1000 % 60, ms % 1000)
}

internal enum class Event(val title: String) {
    QUICK("快速赛"), CUP("霓虹杯"), WORLD_TOUR("世界巡回杯"), TRIAL("计时挑战"), REPLAY("幽灵回放")
}

internal data class Setup(
    val track: Int = 0,
    val weapon: Int = 0,
    val body: Int = 0,
    val lights: Int = 0,
    val tune: Int = 0,
    val level: Int = 0,
    val laps: Int = 1,
    val auto: Boolean = true,
    val guide: Boolean = true,
    val quality: Int = 2,
    val opacity: Int = 85,
    val mirror: Boolean = false,
    val sensitivity: Int = 1,
    val engineVol: Float = 0.8f,
    val musicVol: Float = 0.45f,
    val sfxVol: Float = 0.8f,
    val showFps: Boolean = false,
)

internal data class RacePlan(val event: Event, val setup: Setup) {
    val solo get() = event == Event.TRIAL || event == Event.REPLAY
    val replay get() = event == Event.REPLAY
    val isCup get() = event == Event.CUP || event == Event.WORLD_TOUR
    val key get() = "time.${setup.track}.${if (solo) 0 else setup.laps}"
}

internal val cupPoints = listOf(15, 12, 10, 8, 6, 4, 2, 1)
internal data class Standing(val id: Int, val total: Int, val last: Int)
internal data class Cup(
    val level: Int = 0,
    val rounds: List<List<Int>> = emptyList(),
    val tracks: List<Int> = neonCupTracks,
) {
    val totalRounds get() = tracks.size
    val table
        get() = names.indices.map { id ->
            Standing(id, rounds.sumOf { cupPoints[it.indexOf(id)] }, rounds.lastOrNull()?.indexOf(id) ?: id)
        }.sortedWith(compareByDescending<Standing> { it.total }.thenBy { it.last })
    val rank get() = table.indexOfFirst { it.id == 0 } + 1
    val active get() = rounds.size in 1 until tracks.size
    val finished get() = rounds.size == tracks.size
    val nextTrack get() = tracks.getOrElse(rounds.size) { tracks.first() }
    fun plan(setup: Setup) = setup.copy(track = nextTrack, laps = 2, level = if (active) level else setup.level)
    fun append(plan: Setup, order: List<Int>): Cup {
        val previous = if (active) rounds else emptyList()
        require(previous.size < tracks.size && tracks[previous.size] == plan.track && order.sorted() == names.indices.toList())
        return Cup(plan.level, previous + listOf(order), tracks)
    }

    companion object {
        fun read(level: Int, raw: String, tracks: List<Int> = neonCupTracks): Cup {
            val maxLen = tracks.size * 8
            if (raw.length !in 8..maxLen || raw.length % 8 != 0 || level !in 0..2) return Cup(tracks = tracks)
            val rounds = raw.chunked(8).map { row -> row.map { it - '0' } }
            return if (rounds.all { it.sorted() == names.indices.toList() }) Cup(level, rounds, tracks) else Cup(tracks = tracks)
        }
    }
}

internal fun finishOrder(s: FloatArray) = names.indices.sortedWith(
    compareBy<Int> { s[38 + 32 * it].takeIf { finish -> finish > 0f } ?: Float.POSITIVE_INFINITY }
        .thenByDescending { s[17 + 32 * it] }
)

internal data class RaceResult(
    val plan: RacePlan,
    val time: Float,
    val previousBest: Float,
    val order: List<Int>,
    val stats: FloatArray,
    val record: Boolean,
    val unlocked: Boolean,
)

// 20 Hz at most. Each sample stores seconds, metres, offset, lean, jump height and speed.
// Downsample very long runs in place. Interpolation never advances the physics clock.
internal class Trace {
    private val rows = ArrayList<FloatArray>()
    private var interval = 0.05f
    val duration get() = rows.lastOrNull()?.first() ?: 0f
    fun record(s: FloatArray, ground: Float) {
        if (rows.isNotEmpty() && (s[0] <= duration || (s[4] == 0f && s[0] - duration < interval))) return
        if (rows.size == LIMIT) {
            for (i in 1 until LIMIT / 2) rows[i] = rows[2 * i]
            rows.subList(LIMIT / 2, LIMIT).clear()
            interval *= 2
        }
        rows.add(floatArrayOf(s[0], s[17], s[18], s[15], s[9] - ground, s[16]))
    }

    private fun lower(axis: Int, value: Float): Int {
        var lo = 0
        var hi = rows.lastIndex
        while (hi - lo > 1) {
            val mid = (lo + hi) / 2
            if (rows[mid][axis] < value) lo = mid else hi = mid
        }
        return lo
    }

    private fun ratio(a: Float, b: Float, v: Float) = if (b <= a) 0f else ((v - a) / (b - a)).coerceIn(0f, 1f)
    fun pose(time: Float, out: FloatArray) {
        val i = lower(0, time)
        val a = rows[i]
        val b = rows[i + 1]
        val t = ratio(a[0], b[0], time)
        for (k in a.indices) out[k] = a[k] + (b[k] - a[k]) * t
    }

    fun atDistance(distance: Float): Float {
        val i = lower(1, distance)
        val a = rows[i]
        val b = rows[i + 1]
        return a[0] + (b[0] - a[0]) * ratio(a[1], b[1], distance)
    }

    fun encode(): String {
        val buffer = ByteBuffer.allocate(rows.size * STRIDE)
        rows.forEach { for (value in it) buffer.putFloat(value) }
        return Base64.getEncoder().encodeToString(buffer.array())
    }

    companion object {
        private const val STRIDE = 24
        private const val LIMIT = 12000
        fun read(raw: String?, best: Float, length: Float): Trace? {
            if (raw == null || raw.length > LIMIT * 32 || best <= 0f) return null
            val bytes = try { Base64.getDecoder().decode(raw) } catch (_: IllegalArgumentException) { return null }
            if (bytes.size !in 2 * STRIDE..LIMIT * STRIDE || bytes.size % STRIDE != 0) return null
            val t = Trace()
            val buf = ByteBuffer.wrap(bytes)
            while (buf.hasRemaining()) {
                val row = FloatArray(6) { buf.float }
                if (row.any { !it.isFinite() } || abs(row[2]) > 10 || abs(row[3]) > 2 || abs(row[4]) > 4 || row[5] !in 0f..200f) return null
                val last = t.rows.lastOrNull()
                if (last == null) {
                    if (row[0] != 0f || row[1] != 0f) return null
                } else if (row[0] <= last[0] || row[1] < last[1]) return null
                t.rows.add(row)
            }
            return t.takeIf { it.duration == best && abs(it.rows.last()[1] - length) < 1f }
        }
    }
}

internal class MotoStore(private val prefs: SharedPreferences) {
    private fun int(key: String, max: Int) = prefs.getInt(key, 0).takeIf { it in 0..max } ?: 0
    private fun unitFloat(key: String, default: Float) =
        prefs.getFloat(key, default).takeIf { it.isFinite() }?.coerceIn(0f, 1f) ?: default
    val cup get() = Cup.read(int("cupLevel", 2), prefs.getString("rounds", null).orEmpty(), neonCupTracks)
    val worldTour get() = Cup.read(int("wtCupLevel", 2), prefs.getString("wtRounds", null).orEmpty(), worldTourTracks)
    val rank get() = int("rank", 8)
    val worldTourRank get() = int("wtRank", 8)
    val wins get() = int("wins", Int.MAX_VALUE)
    val unlocked get() = rank in 1..3
    val worldTourUnlocked get() = worldTourRank in 1..3
    val worldTourChampion get() = worldTourRank == 1
    fun cupFor(event: Event) = if (event == Event.WORLD_TOUR) worldTour else cup
    fun isPaintUnlocked(index: Int) = when (index) {
        6 -> unlocked
        7 -> worldTourUnlocked
        else -> index in 0..5
    }
    fun setup(): Setup {
        val rawBody = int("body", paint.lastIndex)
        return Setup(
            track = int("track", circuits.lastIndex),
            weapon = int("weapon", 3),
            body = if (isPaintUnlocked(rawBody)) rawBody else 0,
            lights = int("lights", 5),
            tune = int("tune", 2),
            level = int("level", 2),
            laps = int("laps", 3).coerceAtLeast(1),
            auto = prefs.getBoolean("auto", true),
            guide = prefs.getBoolean("guide", true),
            quality = prefs.getInt("quality", 2).coerceIn(0, 3),
            mirror = prefs.getBoolean("mirror", false),
            sensitivity = prefs.getInt("sensitivity", 1).coerceIn(0, 2),
            opacity = prefs.getInt("opacity", 85).coerceIn(30, 100),
            engineVol = unitFloat("engineVol", 0.8f),
            musicVol = unitFloat("musicVol", 0.45f),
            sfxVol = unitFloat("sfxVol", 0.8f),
            showFps = prefs.getBoolean("showFps", false),
        )
    }

    fun save(s: Setup) = prefs.edit {
        putInt("track", s.track)
        putInt("weapon", s.weapon)
        putInt("body", s.body)
        putInt("lights", s.lights)
        putInt("tune", s.tune)
        putInt("level", s.level)
        putInt("laps", s.laps)
        putBoolean("auto", s.auto)
        putBoolean("guide", s.guide)
        putInt("quality", s.quality)
        putInt("opacity", s.opacity)
        putBoolean("mirror", s.mirror)
        putInt("sensitivity", s.sensitivity)
        putFloat("engineVol", s.engineVol.coerceIn(0f, 1f))
        putFloat("musicVol", s.musicVol.coerceIn(0f, 1f))
        putFloat("sfxVol", s.sfxVol.coerceIn(0f, 1f))
        putBoolean("showFps", s.showFps)
    }

    fun resetCup() = prefs.edit { remove("rounds") }
    fun resetWorldTour() = prefs.edit { remove("wtRounds") }

    fun best(plan: RacePlan) = prefs.getFloat(plan.key, 0f).takeIf { it.isFinite() && it > 0f } ?: 0f
    fun lap(track: Int) = prefs.getFloat("lap.$track", 0f)
    fun ghost(plan: RacePlan, length: Float) =
        Trace.read(prefs.getString("ghost1.${plan.setup.track}", null), best(plan), length)

    // Save the trace and its matching record in the same preferences transaction.
    fun finish(plan: RacePlan, s: FloatArray, stats: FloatArray, trace: Trace?): RaceResult {
        require(!plan.replay && s[4] > 0f)
        val order = finishOrder(s)
        val prevBest = best(plan)
        val record = prevBest == 0f || s[4] < prevBest
        val track = plan.setup.track
        var prize = false
        prefs.edit {
            if (record) putFloat(plan.key, s[4])
            if (plan.solo) {
                if (record) putString("ghost1.$track", requireNotNull(trace).encode())
            } else {
                val fastest = stats.drop(5).filter { it > 0f }.minOrNull() ?: 0f
                if (fastest > 0f && (lap(track) == 0f || fastest < lap(track))) putFloat("lap.$track", fastest)
                if (order.first() == 0) putInt("wins", wins + 1)
                if (plan.event == Event.CUP) {
                    val next = cup.append(plan.setup, order)
                    putInt("cupLevel", next.level)
                    putString("rounds", next.rounds.joinToString("") { it.joinToString("") })
                    if (next.finished) {
                        prize = !unlocked && next.rank <= 3
                        putInt("rank", if (rank == 0) next.rank else min(rank, next.rank))
                    }
                } else if (plan.event == Event.WORLD_TOUR) {
                    val next = worldTour.append(plan.setup, order)
                    putInt("wtCupLevel", next.level)
                    putString("wtRounds", next.rounds.joinToString("") { it.joinToString("") })
                    if (next.finished) {
                        prize = !worldTourUnlocked && next.rank <= 3
                        putInt("wtRank", if (worldTourRank == 0) next.rank else min(worldTourRank, next.rank))
                    }
                }
            }
        }
        return RaceResult(plan, s[4], prevBest, order, stats, record, prize)
    }
}
