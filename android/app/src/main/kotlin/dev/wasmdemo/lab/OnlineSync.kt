package dev.wasmdemo.lab

import kotlin.math.*

internal data class TimedSnapshot(
    val recvSec: Float,
    val frame: SnapshotFrame,
)

internal data class OnlineFrameSample(
    val raceTime: Float,
    val graceLeft: Float,
    val position: Int,
    val localSlot: Int,
    val activeMask: Int,
    val localEvents: Int,
    val raceFinished: Boolean,
    val combatEnabled: Boolean,
    val challenge: SnapshotChallenge,
)

/**
 * Snapshot interpolation (~80ms buffer) for remote riders + smooth reconciliation for local rider,
 * writing directly into MotoRush's 432-float state buffer so Graphics.kt and MotoWorld.kt render
 * multiplayer races with zero duplicate rendering pipelines.
 */
internal class OnlineSyncBuffer(
    private val interpDelaySec: Float = 0.080f,
    private val hardSnapJumpSec: Float = 0.50f,
) {
    private val history = ArrayList<TimedSnapshot>(24)
    private val pendingEvents = IntArray(8)
    private var lastSampleSec = -1f
    private var lastAuthSec = -1f
    private var localSmoothS = 0f
    private var localSmoothX = 0f
    private var localSmoothH = 0f
    private var localSmoothYaw = 0f
    private var localSmoothPitch = 0f
    private var localSmoothInitialized = false

    @Synchronized fun reset() {
        history.clear()
        pendingEvents.fill(0)
        lastSampleSec = -1f
        lastAuthSec = -1f
        localSmoothInitialized = false
    }

    @Synchronized fun push(frame: SnapshotFrame, recvSec: Float) {
        if (history.isNotEmpty()) {
            val prev = history.last()
            if (frame.raceId != prev.frame.raceId || frame.serverTick < prev.frame.serverTick) {
                reset()
            } else if (recvSec - prev.recvSec > hardSnapJumpSec || frame.raceTime - prev.frame.raceTime > hardSnapJumpSec) {
                // Hard snap after big network stall / background resume (PRD 5.6)
                history.clear()
                localSmoothInitialized = false
            }
        }
        for (i in 0 until 8) {
            pendingEvents[i] = pendingEvents[i] or frame.riders[i].events
        }
        history.add(TimedSnapshot(recvSec, frame))
        while (history.size > 16) history.removeAt(0)
        lastAuthSec = recvSec
    }

    @Synchronized fun latest(): SnapshotFrame? = history.lastOrNull()?.frame

    @Synchronized fun sampleInto(
        out: FloatArray,
        road: Road,
        nowSec: Float,
        laps: Int,
        rttMs: Int,
    ): OnlineFrameSample? {
        if (history.isEmpty()) return null
        val latest = history.last()
        val dt = if (lastSampleSec < 0f) 0f else (nowSec - lastSampleSec).coerceIn(0f, 0.1f)
        if (lastSampleSec >= 0f && nowSec - lastSampleSec > hardSnapJumpSec) {
            localSmoothInitialized = false
        }
        lastSampleSec = nowSec

        val f = latest.frame
        val localSlot = f.localSlot.coerceIn(0, 7)

        // Find interpolation pair (a, b) bracketing targetSec = nowSec - interpDelaySec
        val targetSec = nowSec - interpDelaySec
        var aIdx = 0
        var bIdx = history.lastIndex
        if (history.size == 1) {
            aIdx = 0; bIdx = 0
        } else if (targetSec <= history.first().recvSec) {
            aIdx = 0; bIdx = 0
        } else if (targetSec >= history.last().recvSec) {
            aIdx = history.lastIndex - 1; bIdx = history.lastIndex
        } else {
            for (k in 0 until history.lastIndex) {
                if (history[k].recvSec <= targetSec && targetSec <= history[k + 1].recvSec) {
                    aIdx = k; bIdx = k + 1; break
                }
            }
        }
        val sa = history[aIdx]
        val sb = history[bIdx]
        val span = (sb.recvSec - sa.recvSec).coerceAtLeast(1e-4f)
        val alpha = if (aIdx == bIdx) 0f else ((targetSec - sa.recvSec) / span).coerceIn(0f, 1.35f)

        val localAuth = f.riders[localSlot]
        // Header (0..7)
        out[0] = f.raceTime
        out[1] = f.position.toFloat()
        out[2] = road.length
        out[3] = laps.toFloat()
        out[4] = localAuth.finish
        out[5] = 36f
        out[6] = 0f // Never freeze global physics in multiplayer
        out[7] = road.width

        var activeMask = 0
        var localEvents = 0
        val extrapSec = ((nowSec - latest.recvSec).coerceIn(0f, 0.065f) + (rttMs.coerceIn(0, 120) * 0.00025f)).coerceAtMost(0.075f)

        for (i in 0 until 8) {
            val rb = f.riders[i]
            if (rb.active) activeMask = activeMask or (1 shl i)
            val ra = sa.frame.riders[i]
            val rNext = sb.frame.riders[i]

            val sPos: Float
            val xPos: Float
            val hPos: Float
            val yaw: Float
            val pitch: Float
            val lean: Float
            val speed: Float
            val vx: Float
            val steer: Float

            if (i == localSlot) {
                // Smooth local reconciliation with short bounded velocity lead
                val targetS = rb.s + if (rb.crash <= 0f && rb.finish <= 0f) rb.speed * extrapSec else 0f
                val targetX = rb.x + if (rb.crash <= 0f && rb.finish <= 0f) rb.vx * extrapSec * 0.5f else 0f
                val targetH = rb.height
                val targetYaw = rb.yaw
                val targetPitch = rb.pitch
                if (!localSmoothInitialized || rb.crash > 0f || abs(targetS - localSmoothS) > 8f || abs(targetX - localSmoothX) > 2.5f) {
                    localSmoothS = targetS
                    localSmoothX = targetX
                    localSmoothH = targetH
                    localSmoothYaw = targetYaw
                    localSmoothPitch = targetPitch
                    localSmoothInitialized = true
                } else {
                    val blend = 1f - exp(-dt * 20f)
                    localSmoothS += (targetS - localSmoothS) * blend
                    localSmoothX += (targetX - localSmoothX) * blend
                    localSmoothH += (targetH - localSmoothH) * blend
                    localSmoothYaw += (targetYaw - localSmoothYaw) * blend
                    localSmoothPitch += (targetPitch - localSmoothPitch) * blend
                }
                sPos = localSmoothS
                xPos = localSmoothX
                hPos = localSmoothH
                yaw = localSmoothYaw
                pitch = localSmoothPitch
                lean = rb.lean
                speed = rb.speed
                vx = rb.vx
                steer = rb.steer
            } else {
                // Remote rider track-coordinate interpolation (keeps bikes glued to curved roads)
                val jump = abs(rNext.s - ra.s) > 25f || abs(rNext.x - ra.x) > 4f
                val t = if (jump) 1f else alpha
                sPos = ra.s + (rNext.s - ra.s) * t
                xPos = ra.x + (rNext.x - ra.x) * t
                hPos = max(0f, ra.height + (rNext.height - ra.height) * t)
                yaw = ra.yaw + (rNext.yaw - ra.yaw) * t
                pitch = ra.pitch + (rNext.pitch - ra.pitch) * t
                lean = ra.lean + (rNext.lean - ra.lean) * t
                speed = max(0f, ra.speed + (rNext.speed - ra.speed) * t)
                vx = ra.vx + (rNext.vx - ra.vx) * t
                steer = ra.steer + (rNext.steer - ra.steer) * t
            }

            // Reconstruct world pose + quaternion exactly per docs/moto-multiplayer-protocol.md Section 4.2
            val cx = road.sample(sPos, 0)
            val cy = road.sample(sPos, 1)
            val cz = road.sample(sPos, 2)
            val tx = road.sample(sPos, 3)
            val tz = road.sample(sPos, 4)
            val roadPitch = road.sample(sPos, 5)
            val worldX = cx - tz * xPos
            val worldY = cy + hPos
            val worldZ = cz + tx * xPos
            val hy = (atan2(-tx, -tz) + yaw) * 0.5f
            val hp = (roadPitch + pitch) * 0.5f
            val sy = sin(hy); val cyQ = cos(hy)
            val sx = sin(hp); val cxQ = cos(hp)
            val qx = cyQ * sx
            val qy = sy * cxQ
            val qz = -sy * sx
            val qw = cyQ * cxQ

            val ev = pendingEvents[i]
            pendingEvents[i] = 0
            if (i == localSlot) localEvents = ev

            val base = 8 + i * 32
            out[base + 0] = worldX
            out[base + 1] = worldY
            out[base + 2] = worldZ
            out[base + 3] = qx
            out[base + 4] = qy
            out[base + 5] = qz
            out[base + 6] = qw
            out[base + 7] = lean
            out[base + 8] = speed
            out[base + 9] = sPos
            out[base + 10] = xPos
            out[base + 11] = vx
            out[base + 12] = rb.slip
            out[base + 13] = rb.hp
            out[base + 14] = rb.stamina
            out[base + 15] = rb.nitro
            out[base + 16] = if (rb.boosting) 1f else 0f
            out[base + 17] = rb.weapon.toFloat()
            out[base + 18] = rb.attackSide
            out[base + 19] = rb.phase
            out[base + 20] = rb.item.toFloat()
            out[base + 21] = rb.cooldown
            out[base + 22] = rb.crash
            out[base + 23] = rb.stun
            out[base + 24] = ev.toFloat()
            out[base + 25] = rb.hitDir
            out[base + 26] = rb.shield
            out[base + 27] = steer
            out[base + 28] = rb.slide
            out[base + 29] = rb.lap.toFloat()
            out[base + 30] = rb.finish
            out[base + 31] = pitch
        }

        // Section D: 36 Pickup boxes (keep static (s, x) from track init, update kind + wait)
        val boxBase = 8 + 8 * 32
        for (b in 0 until 36) {
            val n = boxBase + b * 4
            if (n + 3 < out.size) {
                val box = f.boxes[b]
                out[n + 2] = box.kind.toFloat()
                // Hide disabled boxes (kind == 0 in Pure Racing) by setting wait > 0
                out[n + 3] = if (box.kind == 0) 99f else box.wait
            }
        }

        // Section E: 8 Oil slicks
        val oilBase = boxBase + 36 * 4
        for (i in 0 until 8) {
            val n = oilBase + i * 3
            if (n + 2 < out.size) {
                val o = f.oil[i]
                out[n + 0] = o.s
                out[n + 1] = o.x
                out[n + 2] = o.life
            }
        }

        return OnlineFrameSample(
            raceTime = f.raceTime,
            graceLeft = f.graceLeft,
            position = f.position,
            localSlot = localSlot,
            activeMask = activeMask,
            localEvents = localEvents,
            raceFinished = f.raceFinished,
            combatEnabled = f.combatEnabled,
            challenge = f.challenge,
        )
    }
}
