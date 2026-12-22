package dev.wasmdemo.lab

import android.content.res.AssetManager
import android.opengl.GLES20.*
import android.opengl.Matrix
import kotlin.math.*

internal data class RiderTag(val id: Int, val name: String, val x: Float, val y: Float, val gapM: Int, val color: Int)

internal class Graphics(private val assets: AssetManager, private val instanced: Boolean) {
    private var shaders: ShaderLib? = null
    private var whiteTex = 0
    private var noiseTex = 0
    private var leatherNormTex = 0
    private var smokeTex = 0
    private var flareTex = 0
    private var ribbonTex = 0
    private var skyDome: StaticMesh? = null

    private var motoAssets: MotoAssets? = null
    private var bikes: Array<BikeRig?> = arrayOfNulls(8)
    private var playerBody = -1
    private var playerLights = -1
    private var garageScene: GarageScene? = null
    private var trackScene: TrackScene? = null
    private var activeTrackId = -1
    private var arenaScene: ArenaScene? = null
    private var physicsScene: PhysicsScene? = null
    private var ribbons: RibbonTrails? = null
    private var fx: ImpactFx? = null
    private var screenFx: ScreenFx? = null
    private val proxyList = InstanceList(8)
    val chase = ChaseCamera()

    private var vpW = 1080
    private var vpH = 1920
    var aspect = 1f
        private set

    private val proj = FloatArray(16)
    private val view = FloatArray(16)
    private val vp = FloatArray(16)
    private val mv = FloatArray(16)
    private val mvp = FloatArray(16)
    private val rootMat = FloatArray(16)
    private val screenPt = FloatArray(4)

    fun init() {
        releaseAll()
        shaders = ShaderLib()
        whiteTex = uploadTexture(createSolidBitmap(-1), mipmap = false)
        noiseTex = noiseTexture256(951)
        leatherNormTex = uploadTexture(loadAssetBitmap(assets, "leather-normal") ?: createSolidBitmap(0xFF8080FF.toInt()), repeatX = true, repeatY = true)
        smokeTex = uploadTexture(radialGlowBitmap(0xBEC9E0, 128, 0.85f, 0.25f), mipmap = false)
        flareTex = uploadTexture(radialGlowBitmap(0xFFF1C0, 128, 1f, 0.22f), mipmap = false)
        ribbonTex = uploadTexture(ribbonAlphaBitmap(), mipmap = false)
        val sd = buildSphere(36, 20)
        skyDome = StaticMesh(sd.toBuffer(), sd.vertexCount)
        glEnable(GL_DEPTH_TEST)
        glDepthFunc(GL_LEQUAL)
        glClearColor(0.08f, 0.09f, 0.2f, 1f)
    }

    fun resize(w: Int, h: Int) {
        vpW = w.coerceAtLeast(1)
        vpH = h.coerceAtLeast(1)
        glViewport(0, 0, vpW, vpH)
        aspect = vpW.toFloat() / vpH
    }

    fun resetMotoFx() {
        chase.reset()
        ribbons?.reset()
        fx?.reset()
    }

    fun arenaShake(amount: Float) {
        arenaScene?.triggerShake(amount)
    }

    private fun ensureMotoAssets(): MotoAssets {
        return motoAssets ?: MotoAssets.create(leatherNormTex, whiteTex).also {
            motoAssets = it
            ribbons = RibbonTrails(whiteTex, ribbonTex)
            fx = ImpactFx(whiteTex, smokeTex, flareTex)
            screenFx = ScreenFx()
        }
    }

    private fun ensurePlayerBike(bodyIdx: Int, lightIdx: Int): BikeRig {
        val b = bodyIdx.coerceIn(0, paint.lastIndex)
        val l = lightIdx.coerceIn(0, neon.lastIndex)
        if (bikes[0] == null || playerBody != b || playerLights != l) {
            bikes[0]?.dispose()
            bikes[0] = BikeRig(0, paint[b], neon[l], high = true, ensureMotoAssets())
            playerBody = b
            playerLights = l
        }
        return bikes[0]!!
    }

    private fun ensureRivalBike(id: Int): BikeRig {
        return bikes[id] ?: BikeRig(id, riders[id], riders[id], high = false, ensureMotoAssets()).also {
            bikes[id] = it
        }
    }

    fun physics(data: FloatArray) {
        val sh = shaders ?: return
        val sc = physicsScene ?: PhysicsScene(whiteTex).also { physicsScene = it }
        glViewport(0, 0, vpW, vpH)
        sc.render(sh, data, aspect, instanced)
    }

    fun arena(data: FloatArray, t: Float, dt: Float, yaw: Float, pitch: Float, face: Float, moving: Boolean, wave: Float, radius: Float) {
        val sh = shaders ?: return
        val sc = arenaScene ?: ArenaScene(whiteTex, skyDome!!).also { arenaScene = it }
        glViewport(0, 0, vpW, vpH)
        sc.render(sh, data, t, dt, yaw, pitch, face, moving, wave, radius, aspect, instanced)
    }

    private var previewRoad: Road? = null
    private var previewRoadTrack = -1
    fun setPreviewRoad(trackId: Int, road: Road) {
        previewRoadTrack = trackId
        previewRoad = road
    }

    fun garage(cfg: Setup, angle: Float, showTracks: Boolean, detail: Boolean, dt: Float, time: Float) {
        val sh = shaders ?: return
        val sc = garageScene ?: GarageScene(assets, whiteTex, skyDome!!).also { garageScene = it }
        val hero = ensurePlayerBike(cfg.body, cfg.lights)
        val r = if (previewRoadTrack == cfg.track) previewRoad else null
        sc.render(sh, hero, angle, neon[cfg.lights.coerceIn(0, neon.lastIndex)], showTracks, detail, r, cfg.track, aspect, vpW, vpH, dt, time)
    }

    fun moto(
        s: FloatArray,
        road: Road,
        gates: FloatArray,
        plan: RacePlan,
        ghost: FloatArray?,
        countdown: Float,
        dt: Float,
        time: Float,
        podium: Boolean,
        podiumTime: Float,
        replayOrbit: Boolean,
        tier: Int,
        outTags: MutableList<RiderTag>,
    ) {
        outTags.clear()
        val sh = shaders ?: return
        val cfg = plan.setup
        val ma = ensureMotoAssets()
        if (trackScene == null || activeTrackId != cfg.track) {
            trackScene?.dispose()
            trackScene = TrackScene(cfg.track, road, gates, assets, whiteTex, noiseTex, skyDome!!)
            activeTrackId = cfg.track
        }
        val ts = trackScene!!
        val hero = ensurePlayerBike(cfg.body, cfg.lights)
        val playerDist = s[17]
        val playerOffset = s[18]
        val playerSpeed = s[16]
        val playerLean = s[15]
        val playerY = s[9]
        val playerGround = road.sample(playerDist, 1)
        val flight = max(0f, playerY - playerGround)
        val playerEvents = s[32].toInt()
        val wrecked = s[30] > 0f && !plan.replay
        val playerBoost = !plan.replay && s[24] > 0f && !wrecked

        // 1. Update camera
        val hitPower = when {
            playerEvents and 2 != 0 -> 1.3f
            playerEvents and 4 != 0 -> 0.52f + min(0.52f, playerSpeed / 115f)
            playerEvents and 1 != 0 -> 0.83f
            playerEvents and 8 != 0 -> 0.48f
            playerEvents and (1024 or 2048) != 0 -> 0.34f
            else -> 0f
        }
        val hitSide = if (playerEvents and 4 != 0) sign(playerOffset) else -s[33]
        val touchdown = if (podium || replayOrbit) 0f else chase.update(
            road, playerDist, playerSpeed, playerOffset, playerLean, playerY,
            wrecked, playerBoost, playerEvents, hitSide, hitPower, countdown, aspect, dt, time,
        )
        if (podium) {
            chase.podium(road, playerDist, playerOffset, s[8], playerY, s[10], podiumTime, aspect > 1.2f, aspect)
        } else if (replayOrbit && plan.replay) {
            val ang = 0.85f + time * 0.42f
            val rad = if (aspect < 1f) 5.8f else 4.9f
            chase.eyeX = road.x(playerDist + cos(ang) * rad, playerOffset + sin(ang) * rad)
            chase.eyeY = playerY + 1.55f
            chase.eyeZ = road.z(playerDist + cos(ang) * rad, playerOffset + sin(ang) * rad)
            chase.tgtX = road.x(playerDist, playerOffset)
            chase.tgtY = playerY + 0.85f
            chase.tgtZ = road.z(playerDist, playerOffset)
            chase.fov = if (aspect < 1f) 54f else 46f
            chase.camBank = 0f
            chase.lensSpeed = 0f; chase.lensNitro = 0f; chase.lensBurst = 0f; chase.lensImpact = 0f
        }

        glViewport(0, 0, vpW, vpH)
        glClearColor(0.12f, 0.14f, 0.3f, 1f)
        glClear(GL_COLOR_BUFFER_BIT or GL_DEPTH_BUFFER_BIT)
        Matrix.perspectiveM(proj, 0, chase.fov, aspect, 0.18f, 1500f)
        if (chase.camBank != 0f) Matrix.rotateM(proj, 0, chase.camBank * 57.29578f, 0f, 0f, 1f)
        Matrix.setLookAtM(view, 0, chase.eyeX, chase.eyeY, chase.eyeZ, chase.tgtX, chase.tgtY, chase.tgtZ, 0f, 1f, 0f)
        Matrix.multiplyMM(vp, 0, proj, 0, view, 0)
        chase.updateFocus(road, playerDist, playerOffset, flight, vp)

        glDisable(GL_CULL_FACE)
        // 2. Render sky, ocean, asphalt, cliffs/skyscrapers/spires, gantry, racing line, gates, pickups, rain
        ts.drawWorld(sh, vp, view, chase.eyeX, chase.eyeY, chase.eyeZ, playerDist, s, plan.solo, cfg.guide, podium, tier, time, instanced)

        // 3. Render motorcycles & riders + collect flames, exhaust ribbons, weapon trails & particles
        val sfx = screenFx!!
        val rb = ribbons!!
        val pfx = fx!!
        sfx.clearFlames()
        proxyList.clear()
        val cutoff = 42f + tier * 20f
        ts.prepareRiderLights(sh, chase.eyeX, chase.eyeY, chase.eyeZ, vp)

        val count = if (plan.solo || podium) 1 else 8
        for (i in 0 until count) {
            val base = 8 + 32 * i
            if (i > 0 && s[base + 30] > 0f) continue
            val d = if (i == 0) 0f else road.delta(playerDist, s[base + 9])
            if (i > 0) {
                if (d >= cutoff && d < 210f) {
                    fillPose(rootMat, s, base)
                    proxyList.addHex(rootMat, riders[i])
                    continue
                }
                if (d < -3.8f || d >= cutoff) continue
            }

            if (i == 0 && plan.replay) {
                road.fillMatrix(rootMat, playerDist, playerOffset, flight)
            } else {
                fillPose(rootMat, s, base)
            }
            val rig = if (i == 0) hero else ensureRivalBike(i)
            val lean = s[base + 7]
            val steer = s[base + 27]
            val spd = s[base + 8]
            val bst = if (i == 0 && plan.replay) false else (s[base + 16] > 0f && s[base + 22] <= 0f)
            val stun = if (plan.replay) 0f else s[base + 23]
            val crash = if (plan.replay) 0f else s[base + 22]
            val hitDir = if (plan.replay) 0f else s[base + 25]
            val side = if (plan.replay) 0f else s[base + 18]
            val phase = if (plan.replay) 0f else s[base + 19]
            val weapon = if (plan.replay) 0 else s[base + 17].toInt()
            val gDrop = if (i == 0) flight else max(0f, s[base + 1] - road.sample(s[base + 9], 1))
            val events = if (plan.replay) 0 else s[base + 24].toInt()

            val colHex = if (i == 0) paint[cfg.body.coerceIn(0, paint.lastIndex)] else riders[i]
            val exR = (if (i == 0) 0.04f else (colHex shr 16 and 255) / 255f)
            val exG = (if (i == 0) 0.52f else (colHex shr 8 and 255) / 255f)
            val exB = (if (i == 0) 1.0f else (colHex and 255) / 255f)
            val rx = rootMat[0]; val ry = rootMat[1]; val rz = rootMat[2]
            val fxX = -rootMat[8]; val fxZ = -rootMat[10]

            var tipSeen = false
            rig.draw(
                sh, rootMat, lean, steer, spd, bst, stun, crash, hitDir, side, phase, weapon, dt, time,
                showroom = false, groundDrop = gDrop,
                onFlame = { fm, len -> sfx.addFlame(fm, len) },
                onExhaust = { lNoz, rNoz ->
                    val on = bst && (i > 0 || tier > 0)
                    rb.feed(i * 3, lNoz[0], lNoz[1], lNoz[2], rx, ry, rz, if (i == 0) 0.19f else 0.1f, exR, exG, exB, on, dt)
                    rb.feed(i * 3 + 1, rNoz[0], rNoz[1], rNoz[2], rx, ry, rz, if (i == 0) 0.19f else 0.1f, exR, exG, exB, on, dt)
                },
                onTip = { tw ->
                    tipSeen = true
                    rb.feed(i * 3 + 2, tw[12], tw[13], tw[14], 0f, 1f, 0f, 0.14f, 1f, 0.75f, 0.22f, side != 0f && phase >= 0f && phase < 1.3f, dt, true, rootMat[12], rootMat[13], rootMat[14])
                },
            )
            if (!tipSeen) {
                rb.feed(i * 3 + 2, rootMat[12], rootMat[13] + 1f, rootMat[14], 0f, 1f, 0f, 0.14f, 1f, 0.75f, 0.22f, false, dt, true, rootMat[12], rootMat[13], rootMat[14])
            }
            if (!plan.replay && (dt > 0f || events != 0)) {
                pfx.emitBike(i, events, s[base + 10], lean, s[base + 12], spd, bst, crash > 0f, rootMat[12], rootMat[13], rootMat[14], fxX, fxZ, dt, tier, if (i == 0) touchdown else 0f)
            }
            ts.prepareRiderLights(sh, chase.eyeX, chase.eyeY, chase.eyeZ, vp)

            // Collect projected screen coords for rival floating badges (only rivals within 5..75m ahead!)
            if (i > 0 && d in 3f..72f) {
                Matrix.multiplyMV(screenPt, 0, vp, 0, floatArrayOf(rootMat[12], rootMat[13] + 2.1f, rootMat[14], 1f), 0)
                if (screenPt[3] > 0.1f) {
                    val nx = screenPt[0] / screenPt[3]
                    val ny = screenPt[1] / screenPt[3]
                    if (nx in -0.92f..0.92f && ny in -0.82f..0.82f) {
                        outTags.add(RiderTag(i, names[i], (nx + 1f) * 0.5f, (1f - ny) * 0.5f, d.roundToInt(), riders[i]))
                    }
                }
            }
        }

        // Distant proxy rival silhouettes
        if (proxyList.count > 0) {
            ts.prepareRiderLights(sh, chase.eyeX, chase.eyeY, chase.eyeZ, vp)
            glBindTexture(GL_TEXTURE_2D, whiteTex)
            glUniform4f(sh.lit.u("uMat"), 0.55f, 0.2f, 0f, 0f)
            proxyList.draw(ma.proxyMesh.vbo, ma.proxyMesh.vertexCount, instanced)
        }

        // 4. Translucent Fresnel scanline ghost pace bike in Time Trial mode
        if (!plan.replay && ghost != null && !podium) {
            val gap = ghost[1] - playerDist
            val distApart = hypot(gap, ghost[2] - playerOffset)
            if (gap in -2f..155f && distApart > 0.65f) {
                val fade = ((distApart - 0.65f) / 1.35f).coerceIn(0f, 1f)
                road.fillMatrix(rootMat, ghost[1], ghost[2], ghost[4])
                if (ghost[3] != 0f) Matrix.rotateM(rootMat, 0, ghost[3] * 57.29578f, 0f, 0f, 1f)
                Matrix.multiplyMM(mv, 0, view, 0, rootMat, 0)
                Matrix.multiplyMM(mvp, 0, proj, 0, mv, 0)
                glEnable(GL_BLEND)
                glBlendFunc(GL_ONE, GL_ONE)
                glDepthMask(false)
                val gsh = sh.ghost
                gsh.use()
                glUniformMatrix4fv(gsh.u("uMVP"), 1, false, mvp, 0)
                glUniformMatrix4fv(gsh.u("uMV"), 1, false, mv, 0)
                glUniform1f(gsh.u("uFade"), fade)
                hero.ghostMesh.drawSingle(rootMat)
                glDepthMask(true)
                glDisable(GL_BLEND)
            }
        }

        // 5. Exhaust plasma flames, wake/weapon ribbons, spark/smoke particles, lens vignette & slipstream streaks
        sfx.drawFlames(sh, view, proj, instanced)
        rb.draw(sh, vp)
        pfx.stepAndDraw(sh, vp, view, dt, chase.eyeX, chase.eyeY, chase.eyeZ, instanced)
        if (!podium && !replayOrbit) sfx.drawOverlay(sh, chase, tier)
    }

    private fun fillPose(out: FloatArray, data: FloatArray, i: Int) {
        val x = data[i + 3]; val y = data[i + 4]; val z = data[i + 5]; val w = data[i + 6]
        Matrix.setIdentityM(out, 0)
        Matrix.translateM(out, 0, data[i], data[i + 1], data[i + 2])
        out[0] = 1f - 2f * (y * y + z * z)
        out[1] = 2f * (x * y + z * w)
        out[2] = 2f * (x * z - y * w)
        out[4] = 2f * (x * y - z * w)
        out[5] = 1f - 2f * (x * x + z * z)
        out[6] = 2f * (y * z + x * w)
        out[8] = 2f * (x * z + y * w)
        out[9] = 2f * (y * z - x * w)
        out[10] = 1f - 2f * (x * x + y * y)
    }

    private fun releaseAll() {
        bikes.forEach { it?.dispose() }
        bikes = arrayOfNulls(8)
        playerBody = -1; playerLights = -1
        garageScene?.dispose(); garageScene = null
        trackScene?.dispose(); trackScene = null; activeTrackId = -1
        arenaScene?.dispose(); arenaScene = null
        physicsScene?.dispose(); physicsScene = null
        ribbons?.dispose(); ribbons = null
        fx?.dispose(); fx = null
        screenFx?.dispose(); screenFx = null
        motoAssets?.dispose(); motoAssets = null
        skyDome?.dispose(); skyDome = null
        shaders?.dispose(); shaders = null
        val t = listOf(whiteTex, noiseTex, leatherNormTex, smokeTex, flareTex, ribbonTex).filter { it != 0 }
        if (t.isNotEmpty()) glDeleteTextures(t.size, t.toIntArray(), 0)
        whiteTex = 0; noiseTex = 0; leatherNormTex = 0; smokeTex = 0; flareTex = 0; ribbonTex = 0
    }

    fun dispose() = releaseAll()
}
