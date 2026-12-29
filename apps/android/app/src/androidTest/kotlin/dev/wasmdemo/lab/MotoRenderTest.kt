package dev.wasmdemo.lab

import android.opengl.EGL14.*
import android.opengl.EGLConfig
import android.opengl.GLES20
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test

class MotoRenderTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val prefs = context.getSharedPreferences("testMotoRenderer", 0)
    private val store = MotoStore(prefs)

    @Test fun surfaceHandoffDoesNotAdvanceOrResetTheRace() {
        val session = RaceSession()
        var token = session.attach()
        session.reset(token, RacePlan(Event.QUICK, Setup(laps = 3)))
        val round = session.round!!
        round.prepare(store)
        var recoveries = 0
        var crashed = false
        repeat(30) {
            // Force a crash into the barrier and transfer the live simulation mid-crash.
            var steps = 0
            while (!crashed && steps++ < 400) {
                round.advance(store, .1f, false, false, 0, 0, 1f, null)
                crashed = round.data[30] > 0f
            }
            assertTrue(crashed)
            val snapshot = round.data.copyOf()
            session.detach(token)
            token = session.attach()
            session.frame(token) { resumed, _ ->
                assertSame(round, resumed)
                resumed!!.prepare(store)
                resumed.advance(store, 0f, true, true, 0, 0, 0f, null)
                assertArrayEquals(snapshot, resumed.data, 0f)
            }
            repeat(30) {
                if (crashed) {
                    round.advance(store, .1f, false, false, 0, 0, 1f, null)
                    if (round.data[30] == 0f) {
                        assertEquals(100f, round.data[21], 0f)
                        crashed = false
                        recoveries++
                    }
                }
            }
        }
        assertEquals(30, recoveries)
        session.reset(token, null)
    }

    @Test fun countdownTrialReplayAndPodiumSurviveReattachment() {
        prefs.edit().clear().commit()
        val session = RaceSession()
        var token = session.attach()
        fun reattach(round: MotoRound) {
            val time = round.data[0]
            val countdown = round.countdown
            session.detach(token)
            token = session.attach()
            assertSame(round, session.round)
            round.prepare(store)
            round.advance(store, 0f, true, true, 0, 0, 0f, null)
            assertEquals(time, round.data[0], 0f)
            assertEquals(countdown, round.countdown, 0f)
        }
        try {
            for (event in listOf(Event.TRIAL, Event.REPLAY, Event.CUP)) {
                session.reset(token, RacePlan(event, Setup()))
                val round = session.round!!
                round.prepare(store)
                if (event == Event.REPLAY) {
                    round.playback = 2f
                    round.replayOrbit = true
                    round.advance(store, 0f, true, true, 0, 0, 0f, .5f)
                    assertTrue(round.data[0] > 0f)
                } else {
                    repeat(10) { round.advance(store, .1f, false, false, 0, 0, 0f, null) }
                    assertTrue(round.countdown in 1.9f..2.1f)
                }
                reattach(round)
                var steps = 0
                while (!round.ended && steps++ < 4200) {
                    round.advance(store, .1f, false, false, 0, 0, 0f, null)
                    if (steps == 120) reattach(round)
                }
                assertTrue(round.ended)
                val result = round.status(emptyList(), true).result
                reattach(round)
                assertSame(result, round.status(emptyList(), true).result)
            }
            assertEquals(1, store.cup.rounds.size)
        } finally {
            session.reset(token, null)
            prefs.edit().clear().commit()
        }
    }

    @Test fun renderRemoteRivalsOnEveryTrackAndTier() {
        val display = eglGetDisplay(EGL_DEFAULT_DISPLAY)
        assertTrue(eglInitialize(display, null, 0, null, 0))
        val configs = arrayOfNulls<EGLConfig>(1)
        val attrs = intArrayOf(EGL_SURFACE_TYPE, EGL_PBUFFER_BIT, EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
            EGL_DEPTH_SIZE, 16, EGL_NONE)
        assertTrue(eglChooseConfig(display, attrs, 0, configs, 0, 1, IntArray(1), 0))
        val version = if (context.getSystemService(android.app.ActivityManager::class.java)
                .deviceConfigurationInfo.reqGlEsVersion >= 0x30000) 3 else 2
        val surface = eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL_WIDTH, 128, EGL_HEIGHT, 72, EGL_NONE), 0)
        val gl = eglCreateContext(display, configs[0], EGL_NO_CONTEXT, intArrayOf(EGL_CONTEXT_CLIENT_VERSION, version, EGL_NONE), 0)
        // Exercise construction before makeCurrent, as on the Compose thread.
        val graphics = Graphics(context.assets, version == 3)
        try {
            assertTrue(eglMakeCurrent(display, surface, surface, gl))
            graphics.init()
            graphics.resize(128, 72)
            val tags = ArrayList<RiderTag>()
            for (track in circuits.indices) {
                MotoRound(RacePlan(Event.QUICK, Setup(track))).use { round ->
                    round.prepare(store)
                    for (tier in 0..3) for (far in listOf(0, 1, 2, 7)) {
                        val s = round.data
                        for (i in 1..7) s[17 + 32 * i] = s[17] + if (i <= far) 115f + i else 8f + i
                        graphics.moto(s, round.road, round.gates, round.plan, null, 0f, .016f, 0f,
                            false, 0f, false, tier, tags)
                        assertEquals("track=$track tier=$tier far=$far", GLES20.GL_NO_ERROR, GLES20.glGetError())
                    }
                }
            }
            graphics.dispose()
        } finally {
            eglMakeCurrent(display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT)
            eglDestroyContext(display, gl)
            eglDestroySurface(display, surface)
            eglTerminate(display)
        }
    }
}
