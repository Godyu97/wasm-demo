package dev.wasmdemo.lab

import org.junit.Assert.*
import org.junit.Test

class MotoTest {
    @Test fun smallWindowsKeepLabelsInsideMeasuredBounds() {
        for (extent in listOf(0, 10, 248, 249, 480, 539, 540, 720, 1080)) {
            for (fraction in listOf(0f, .1f, .5f, .9f, 1f)) {
                assertTrue(tagOrigin(fraction, extent, 47, 160, 330) in 0..maxOf(0, extent - 47))
                assertTrue(tagOrigin(fraction, extent, 135, 20, 96) in 0..maxOf(0, extent - 135))
            }
        }
    }

    @Test fun lineWindowIncludesEveryVisibleSegmentAcrossLapSeams() {
        for (length in listOf(2568f, 3200f, 3800f, 3450f, 3050f, 4100f, 3650f)) {
            val road = Road(FloatArray(1536 * 7), length, 8f)
            for (s in listOf(-100f, 0f, 57f, length - 118f, length - 50f, length - .01f, 2 * length + .1f)) {
                val included = BooleanArray(road.count)
                road.visibleLine(s) { first, vertices ->
                    assertEquals(0, first % 6)
                    assertEquals(0, vertices % 6)
                    for (i in first / 6 until (first + vertices) / 6) {
                        assertFalse(included[i])
                        included[i] = true
                    }
                }
                assertTrue(included.count { it } in 1..73)
                for (i in included.indices) {
                    val d = road.delta(s, i * road.step)
                    if (d <= 118f && d + road.step >= 2f) assertTrue(included[i])
                }
            }
        }
    }

    @Test fun onlyTheCurrentSurfaceCanControlTheSameRound() {
        val session = RaceSession()
        val first = session.attach()
        val plan = RacePlan(Event.QUICK, Setup())
        val id = session.reset(first, plan)
        val round = session.round!!
        val second = session.attach()
        session.detach(first)
        session.reset(first, null)
        session.frame(first) { _, _ -> fail("Detached surface still owns the race") }
        var draws = 0
        session.frame(second) { active, generation ->
            assertSame(round, active)
            assertEquals(id, generation)
            draws++
        }
        assertEquals(1, draws)
        session.reset(second, plan)
        assertNotSame(round, session.round)
        session.reset(second, null)
        assertNull(session.round)
    }

    private val order=(0..7).toList()
    @Test fun sevenRoutesHaveIndividualMedals() {
        assertEquals(7, circuits.size)
        assertEquals(circuits.size, circuitTraits.size)
        assertEquals(circuits.size, circuitTags.size)
        assertEquals(circuits.size, targets.size)
        for (id in circuits.indices) {
            targets[id].forEachIndexed { rank, seconds -> assertEquals(rank, medalIndex(id, seconds.toFloat())) }
            assertEquals(-1, medalIndex(id, targets[id].last() + .01f))
        }
    }

    @Test fun lockedDifficultyTieBreakAndNewSeason(){
        val first=Cup().append(Setup(level=2),order)
        val next=first.plan(Setup())
        assertEquals(2,next.level)
        assertEquals(2,next.laps)
        assertEquals(1,next.track)
        val tie=first.append(next, listOf(1,0)+order.drop(2))
        assertEquals(27,tie.table.first().total)
        assertEquals(2,tie.rank)
        val last=tie.append(tie.plan(Setup()),order)
        assertEquals(1,last.rank)
        assertEquals(Setup(laps=2),last.plan(Setup()))
        assertEquals(first,last.append(Setup(level=2),order))
        assertEquals(Cup(),Cup.read(1,"0123456701234566"))
        assertEquals(first,Cup.read(2,"01234567"))
    }

    @Test fun worldTourCupFourRoundsAndReadValidation() {
        assertEquals(listOf(3, 4, 5, 6), worldTourTracks)
        var tour = Cup(tracks = worldTourTracks)
        assertEquals(3, tour.nextTrack)
        assertEquals(2, tour.plan(Setup()).laps)
        assertFalse(tour.active)
        assertFalse(tour.finished)

        tour = tour.append(tour.plan(Setup(level = 1)), order)
        assertTrue(tour.active)
        assertEquals(1, tour.level)
        assertEquals(4, tour.nextTrack)

        tour = tour.append(tour.plan(Setup(level = 0)), listOf(1, 0) + order.drop(2))
        assertEquals(5, tour.nextTrack)
        assertEquals(1, tour.level) // locked difficulty

        tour = tour.append(tour.plan(Setup()), order)
        assertEquals(6, tour.nextTrack)
        assertTrue(tour.active)

        val encoded3 = tour.rounds.joinToString("") { it.joinToString("") }
        assertEquals(tour, Cup.read(1, encoded3, worldTourTracks))

        val finished = tour.append(tour.plan(Setup()), order)
        assertTrue(finished.finished)
        assertFalse(finished.active)
        assertEquals(1, finished.rank)
        assertEquals(3, finished.nextTrack)
        assertEquals(4, finished.totalRounds)

        val encoded4 = finished.rounds.joinToString("") { it.joinToString("") }
        assertEquals(finished, Cup.read(1, encoded4, worldTourTracks))
        // Rejects Neon Cup 3-round max length overflow and malformed rows
        assertEquals(Cup(tracks = worldTourTracks), Cup.read(1, encoded4 + "01234567", worldTourTracks))
        assertEquals(Cup(tracks = neonCupTracks), Cup.read(1, encoded4, neonCupTracks))
        assertEquals(Cup(tracks = worldTourTracks), Cup.read(1, "01234566", worldTourTracks))
    }

    @Test fun pickupItemRenamedAndRewardPaintsPresent() {
        assertEquals("涡轮", items[1])
        assertEquals(8, paint.size)
        val s = Setup()
        assertEquals(0.8f, s.engineVol, 0f)
        assertEquals(0.45f, s.musicVol, 0f)
        assertEquals(0.8f, s.sfxVol, 0f)
        assertFalse(s.showFps)
    }

    @Test fun worldTourStorePersistenceIsIndependent() {
        val prefs = InMemoryPrefs()
        val store = MotoStore(prefs)
        val s = FloatArray(264)
        s[4] = 90f
        s[38] = 90f
        for (i in 1..7) s[38 + 32 * i] = 95f + i
        val stats = FloatArray(9) { if (it == 5) 45f else 0f }

        // Save Neon Cup round 1
        val neonPlan = RacePlan(Event.CUP, store.cup.plan(Setup(level = 0)))
        store.finish(neonPlan, s, stats, null)
        assertEquals(1, store.cup.rounds.size)
        assertEquals(0, store.worldTour.rounds.size)

        // Complete full 4-round World Tour Cup
        var lastResult: RaceResult? = null
        for (expectedTrack in worldTourTracks) {
            val wtPlan = RacePlan(Event.WORLD_TOUR, store.worldTour.plan(Setup(level = 2)))
            assertEquals(expectedTrack, wtPlan.setup.track)
            lastResult = store.finish(wtPlan, s, stats, null)
        }
        assertTrue(lastResult!!.unlocked)
        assertTrue(store.worldTourUnlocked)
        assertTrue(store.worldTourChampion)
        assertEquals(1, store.worldTourRank)
        assertEquals(0, store.rank) // Neon Cup podium rank remains independent
        assertFalse(store.unlocked)
        assertEquals(1, store.cup.rounds.size)
        assertEquals(4, store.worldTour.rounds.size)

        // Reward paint 7 unlocked while paint 6 remains locked
        assertFalse(store.isPaintUnlocked(6))
        assertTrue(store.isPaintUnlocked(7))

        // Persist and reload volume/fps setup
        val custom = Setup(body = 7, engineVol = 0.6f, musicVol = 0.25f, sfxVol = 0.9f, showFps = true)
        store.save(custom)
        val reloaded = MotoStore(prefs).setup()
        assertEquals(7, reloaded.body)
        assertEquals(0.6f, reloaded.engineVol, 0f)
        assertEquals(0.25f, reloaded.musicVol, 0f)
        assertEquals(0.9f, reloaded.sfxVol, 0f)
        assertTrue(reloaded.showFps)

        // Resetting World Tour leaves Neon Cup untouched
        store.resetWorldTour()
        assertEquals(0, store.worldTour.rounds.size)
        assertEquals(1, store.cup.rounds.size)
    }

    private class InMemoryPrefs : android.content.SharedPreferences {
        private val data = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = HashMap(data)
        override fun getString(key: String?, defValue: String?): String? = data[key] as? String ?: defValue
        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = data[key] as? MutableSet<String> ?: defValues
        override fun getInt(key: String?, defValue: Int): Int = data[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = data[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = data[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = data[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = data.containsKey(key)
        override fun edit(): android.content.SharedPreferences.Editor = Editor(data)
        override fun registerOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        private class Editor(private val target: HashMap<String, Any?>) : android.content.SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var clearAll = false
            override fun putString(key: String?, value: String?) = apply { pending[key!!] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = apply { pending[key!!] = values }
            override fun putInt(key: String?, value: Int) = apply { pending[key!!] = value }
            override fun putLong(key: String?, value: Long) = apply { pending[key!!] = value }
            override fun putFloat(key: String?, value: Float) = apply { pending[key!!] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { pending[key!!] = value }
            override fun remove(key: String?) = apply { pending[key!!] = null }
            override fun clear() = apply { clearAll = true }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (clearAll) target.clear()
                pending.forEach { (k, v) -> if (v == null) target.remove(k) else target[k] = v }
                pending.clear()
                clearAll = false
            }
        }
    }

    @Test fun finishTimeThenDistance() {
        val s=FloatArray(264)
        s[38]=45f
        s[70]=42f
        s[17+32*6]=500f
        assertEquals(listOf(1,0,6),finishOrder(s).take(3))
    }

    @Test fun ghostInterpolationRestartsAndInvalidRecords(){
        val t=Trace()
        val s=FloatArray(30)
        t.record(s,0f)
        s[0]=2f
        s[17]=20f
        s[18]=2f
        t.record(s,0f)
        s[0]=3f
        s[17]=40f
        t.record(s,0f)
        val encoded=t.encode()
        val replay=Trace.read(encoded,3f,40f)!!
        val pose=FloatArray(6)
        replay.pose(3f,pose)
        assertEquals(40f,pose[1],0f)
        replay.pose(1f,pose)
        assertEquals(1f,pose[2],0f)
        assertEquals(2.5f,replay.atDistance(30f),0f)
        assertNull(Trace.read("?",3f,40f))
        assertNull(Trace.read(encoded,3.1f,40f))
        assertNull(Trace.read(encoded,3f,41f))
        s[0]=4f
        s[17]=39f
        t.record(s,0f)
        assertNull(Trace.read(t.encode(),4f,39f))
    }
}
