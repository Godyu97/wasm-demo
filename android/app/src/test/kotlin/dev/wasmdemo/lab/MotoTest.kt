package dev.wasmdemo.lab

import org.junit.Assert.*
import org.junit.Test

class MotoTest {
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
