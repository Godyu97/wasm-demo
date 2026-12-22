package dev.wasmdemo.lab

import androidx.test.platform.app.InstrumentationRegistry
import dev.wasmdemo.nativecore.*
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class RacingTest {
    @Test fun cameraAndCrowd() {
        Battle(50u).use { a ->
            val first=a.frame(.016f,0f,0f,2u,PI.toFloat()/2).floats()
            assertEquals(-6f,first[0],.01f)
            a.population(1200u)
            val many=a.frame(.016f,0f,-1f,8u,0f).floats()
            assertEquals(4812,many.size)
            assertTrue(many[3]>0)
            a.population(50u)
            assertEquals(212,a.frame(0f,0f,0f,0u,0f).floats().size)
        }
    }

    @Test fun threeRoundsAndSavedTrials() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val prefs=context.getSharedPreferences("testCup",0)
        prefs.edit().clear().commit()
        try {
            for(event in listOf(Event.CUP,Event.TRIAL)) for(track in (if (event == Event.CUP) 0..2 else circuits.indices)) {
                val store=MotoStore(prefs)
                val plan=RacePlan(event,if(event==Event.CUP) store.cup.plan(Setup(weapon=2,tune=1)) else Setup(track))
                val cfg=plan.setup
                assertEquals(track,cfg.track)
                Circuit(track.toUByte()).use { race ->
                    race.configure(cfg.track.toUByte(),cfg.weapon.toUByte(),cfg.level.toUByte(),cfg.laps.toUByte(),plan.solo,cfg.tune.toUByte())
                    val road=race.road().floats()
                    val cue = race.guidance().floats()
                    assertTrue(cue[0] > 0f && cue[1] != 0f && cue[4] >= 2f)
                    assertEquals(0f, cue[3], 0f)
                    var s=race.frame(0.0,0u,0u,0f).floats()
                    assertEquals(cfg.weapon,s[25].toInt())
                    val t=Trace()
                    t.record(s,road[1])
                    while(s[4]==0f && s[0]<420) {
                        s=race.frame(.1,4u,0u,0f).floats(s)
                        val idx=(s[17]/s[2]*(road.size/7)).roundToInt()%(road.size/7)
                        if(plan.solo) t.record(s,road[idx*7+1])
                    }
                    assertTrue(s[4]>0)
                    val stats=race.results().floats()
                    assertEquals(s[4],stats.drop(5).sum(),.001f)
                    val result=store.finish(plan,s,stats,t)
                    assertTrue(result.record)
                    val again=MotoStore(prefs)
                    assertEquals(s[4],again.best(plan),0f)
                    if(plan.solo){
                        val saved=again.ghost(plan,s[2])!!
                        assertEquals(s[4],saved.duration,0f)
                        assertEquals(s[4],saved.atDistance(s[17]),.001f)
                        assertEquals(1,s[1].toInt())
                        assertFalse(again.finish(plan,s,stats,t).record)
                    } else {
                        assertEquals(track+1,again.cup.rounds.size)
                        assertEquals(2,s[3].toInt())
                        assertTrue(stats[6]>0)
                    }
                }
            }
            assertEquals(3,MotoStore(prefs).cup.rounds.size)
            assertTrue(MotoStore(prefs).rank in 1..8)
        } finally { prefs.edit().clear().commit() }
    }
}
