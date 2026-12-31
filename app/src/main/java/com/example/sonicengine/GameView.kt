package com.example.sonicengine

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.*
import kotlin.random.Random

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private var thread: Thread? = null
    private var isPlaying = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var screenW = 0f
    private var screenH = 0f
    private var camX = 0f
    private var camY = 0f

    // Player
    private var sonicX = 220f
    private var sonicY = 180f
    private var velX = 0f
    private var velY = 0f
    private var groundSpeed = 0f
    private var facingRight = true
    private var onGround = false
    private var jumping = false
    private var jumpHeld = false
    private var idleTimer = 0
    private var hurtTimer = 0
    private var spinDashCharge = 0f
    private var isSpinDashing = false
    private var isCrouching = false
    private var rings = 0
    private var score = 0
    private var timeSec = 0
    private var timeFrame = 0
    private var shield = false
    private var superSpeedTimer = 0

    // Sonic 2 style constants (scaled)
    private val ACCEL = 0.046875f * 16f
    private val DECEL = 0.5f * 7f
    private val FRICTION = 0.046875f * 14f
    private val TOP_SPEED = 6.0f * 2.4f
    private val GRAVITY = 0.21875f * 10.5f
    private val JUMP_FORCE = -6.5f * 3.6f
    private val AIR_ACCEL = 0.09375f * 6f
    private val JUMP_RELEASE = -4.0f * 3.0f
    private val SPIN_DASH_MIN = 8f
    private val SPIN_DASH_MAX = 18f

    private val SPRITE_SCALE = 2.05f
    private val CAMERA_ZOOM = 1.62f

    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 32f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(2.5f, 1.5f, 1.5f, Color.BLACK)
    }

    // Animations
    private val animIdle = mutableListOf<Bitmap>()
    private val animIdleLong = mutableListOf<Bitmap>()
    private val animWalk = mutableListOf<Bitmap>()
    private val animRun = mutableListOf<Bitmap>()
    private val animJump = mutableListOf<Bitmap>()
    private val animLookUp = mutableListOf<Bitmap>()
    private val animLookDown = mutableListOf<Bitmap>()
    private var frame = 0
    private var frameTick = 0

    private data class Chunk(val bmp: Bitmap, val x: Float, val y: Float) {
        val rect get() = RectF(x, y, x + bmp.width, y + bmp.height)
    }
    private val chunks = mutableListOf<Chunk>()

    private data class Ring(var x: Float, var y: Float, var vx: Float = 0f, var vy: Float = 0f, var collected: Boolean = false, var scatter: Boolean = false)
    private val ringsList = mutableListOf<Ring>()

    private data class Enemy(var x: Float, var y: Float, var vx: Float, var type: Int, var alive: Boolean = true, var timer: Int = 0)
    private val enemies = mutableListOf<Enemy>()

    private data class Spring(val x: Float, val y: Float, val power: Float = -22f)
    private val springs = mutableListOf<Spring>()

    private data class Spike(val x: Float, val y: Float)
    private val spikes = mutableListOf<Spike>()

    private var goalX = 0f
    private var goalReached = false
    private var goalSpin = 0f

    // Controls
    private var dpadNeutral: Bitmap? = null
    private var dpadUp: Bitmap? = null
    private var dpadDown: Bitmap? = null
    private var dpadLeft: Bitmap? = null
    private var dpadRight: Bitmap? = null
    private var jumpNeutral: Bitmap? = null
    private var jumpPressed: Bitmap? = null
    private var leftDown = false
    private var rightDown = false
    private var upDown = false
    private var downDown = false
    private var jumpDown = false
    private var dpadR = RectF()
    private var jumpR = RectF()

    init {
        holder.addCallback(this)
        isFocusable = true
        loadAssets()
        buildLevel()
    }

    private fun loadBmp(path: String): Bitmap? = try {
        val raw = BitmapFactory.decodeStream(context.assets.open(path))
        Bitmap.createScaledBitmap(raw, (raw.width * SPRITE_SCALE).toInt(), (raw.height * SPRITE_SCALE).toInt(), false)
    } catch (_: Exception) { null }

    private fun loadFolder(folder: String, target: MutableList<Bitmap>) {
        try {
            context.assets.list(folder)?.sorted()?.forEach { f ->
                loadBmp("$folder/$f")?.let { target.add(it) }
            }
        } catch (_: Exception) {}
    }

    private fun loadAssets() {
        loadFolder("animacoes/idle", animIdle)
        loadFolder("animacoes/idle_long", animIdleLong)
        loadFolder("animacoes/walk", animWalk)
        loadFolder("animacoes/run", animRun)
        loadFolder("animacoes/jump", animJump)
        loadFolder("animacoes/look_up", animLookUp)
        loadFolder("animacoes/look_down", animLookDown)
        try {
            dpadNeutral = BitmapFactory.decodeStream(context.assets.open("controles/dpad_neutral.png"))
            dpadUp = BitmapFactory.decodeStream(context.assets.open("controles/dpad_up.png"))
            dpadDown = BitmapFactory.decodeStream(context.assets.open("controles/dpad_down.png"))
            dpadLeft = BitmapFactory.decodeStream(context.assets.open("controles/dpad_left.png"))
            dpadRight = BitmapFactory.decodeStream(context.assets.open("controles/dpad_right.png"))
            jumpNeutral = BitmapFactory.decodeStream(context.assets.open("controles/jump_neutral.png"))
            jumpPressed = BitmapFactory.decodeStream(context.assets.open("controles/jump_pressed.png"))
        } catch (_: Exception) {}
    }

    private fun buildLevel() {
        val chunkScale = 1.42f
        val bottomY = 620f
        val chunkW = 256f * chunkScale
        val heights = listOf(0f,0f,0f,0f,-16f,-32f,-48f,-32f,-16f,0f,0f,-20f,-40f,-60f,-40f,-20f,0f,0f,0f,0f,0f,-12f,-28f,-48f,-28f,-12f,0f,0f,0f)

        heights.forEachIndexed { i, h ->
            try {
                val idx = (i % 16) + 1
                val bmp = BitmapFactory.decodeStream(context.assets.open(String.format("chunks/chunk_%02d.png", idx)))
                val sc = Bitmap.createScaledBitmap(bmp, (bmp.width * chunkScale).toInt(), (bmp.height * chunkScale).toInt(), false)
                val x = i * (chunkW - 4f)
                val y = bottomY - sc.height + h
                chunks.add(Chunk(sc, x, y))
            } catch (_: Exception) {}
        }

        // Rings
        for (i in 0 until 40) {
            ringsList.add(Ring(400f + i * 180f, 380f - (i % 5) * 20f))
        }

        // Enemies
        enemies.add(Enemy(900f, 480f, 1.2f, 0))
        enemies.add(Enemy(1600f, 420f, -1.0f, 0))
        enemies.add(Enemy(2400f, 360f, 0.6f, 1))
        enemies.add(Enemy(3200f, 300f, -0.5f, 1))

        // Springs & Spikes
        springs.add(Spring(1200f, 500f))
        springs.add(Spring(2800f, 440f, -26f))
        spikes.add(Spike(700f, 560f))
        spikes.add(Spike(1800f, 500f))

        goalX = chunks.lastOrNull()?.x?.plus(200f) ?: 5000f
        if (chunks.isNotEmpty()) {
            sonicX = 180f
            sonicY = chunks[0].y - 58f
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        val dpadSize = 168f
        val jumpSize = 132f
        val m = 12f
        dpadR = RectF(m, screenH - dpadSize - m, m + dpadSize, screenH - m)
        jumpR = RectF(screenW - jumpSize - m, screenH - jumpSize - m, screenW - m, screenH - m)
        isPlaying = true
        thread = Thread(this).apply { start() }
    }

    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hgt: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) {
        isPlaying = false
        try { thread?.join() } catch (_: Exception) {}
    }

    override fun run() {
        while (isPlaying) {
            val start = System.currentTimeMillis()
            update()
            draw()
            val elapsed = System.currentTimeMillis() - start
            val sleep = 16L - elapsed
            if (sleep > 0) try { Thread.sleep(sleep) } catch (_: Exception) {}
        }
    }

    private fun update() {
        if (goalReached) {
            goalSpin += 0.15f
            return
        }
        if (hurtTimer > 0) hurtTimer--
        if (superSpeedTimer > 0) superSpeedTimer--

        val topSpd = if (superSpeedTimer > 0) TOP_SPEED * 1.45f else TOP_SPEED

        // Input & Physics
        isCrouching = downDown && onGround && abs(groundSpeed) < 0.4f && !isSpinDashing

        if (isSpinDashing) {
            if (jumpDown && onGround) {
                spinDashCharge = min(spinDashCharge + 0.35f, SPIN_DASH_MAX)
            } else {
                // Release
                groundSpeed = if (facingRight) spinDashCharge else -spinDashCharge
                isSpinDashing = false
                spinDashCharge = 0f
            }
        } else if (onGround) {
            if (downDown && jumpDown && abs(groundSpeed) < 0.5f && !isSpinDashing) {
                isSpinDashing = true
                spinDashCharge = SPIN_DASH_MIN
            } else if (leftDown && !rightDown && !isCrouching) {
                if (groundSpeed > 0.2f) groundSpeed -= DECEL else groundSpeed -= ACCEL
                facingRight = false
            } else if (rightDown && !leftDown && !isCrouching) {
                if (groundSpeed < -0.2f) groundSpeed += DECEL else groundSpeed += ACCEL
                facingRight = true
            } else if (!leftDown && !rightDown) {
                if (abs(groundSpeed) < FRICTION) groundSpeed = 0f
                else groundSpeed -= FRICTION * sign(groundSpeed)
            }
            groundSpeed = groundSpeed.coerceIn(-topSpd, topSpd)
            velX = groundSpeed
        } else {
            if (leftDown) velX -= AIR_ACCEL
            if (rightDown) velX += AIR_ACCEL
            velX = velX.coerceIn(-topSpd * 0.9f, topSpd * 0.9f)
            groundSpeed = velX
        }

        // Jump
        if (jumpDown && onGround && !jumping && !isSpinDashing && hurtTimer == 0) {
            velY = JUMP_FORCE
            jumping = true
            onGround = false
            jumpHeld = true
        }
        if (!jumpDown) jumpHeld = false
        if (!onGround && !jumpHeld && velY < JUMP_RELEASE) velY = JUMP_RELEASE

        if (!onGround) velY += GRAVITY
        velY = min(velY, 16f)

        sonicX += velX
        sonicY += velY

        // Sensor collision (A/B ground, E/F wall, C/D ceiling simplified)
        onGround = false
        val footL = sonicX + 14f
        val footR = sonicX + 44f
        val footY = sonicY + 52f
        val headY = sonicY + 8f
        var groundY = Float.MAX_VALUE

        for (ch in chunks) {
            val r = ch.rect
            // Ground sensors
            if (footR > r.left + 4 && footL < r.right - 4) {
                if (footY >= r.top - 4 && footY <= r.top + 28 && velY >= -0.5f) {
                    if (r.top < groundY) groundY = r.top
                }
            }
            // Wall sensors
            if (footY > r.top + 16 && headY < r.bottom - 6) {
                if (velX > 0 && footR > r.left && footL < r.left + 18) {
                    sonicX = r.left - 46
                    velX = 0f; groundSpeed = 0f
                } else if (velX < 0 && footL < r.right && footR > r.right - 18) {
                    sonicX = r.right + 2
                    velX = 0f; groundSpeed = 0f
                }
            }
            // Ceiling
            if (velY < 0 && footR > r.left + 8 && footL < r.right - 8 && headY < r.bottom && headY > r.bottom - 20) {
                velY = 0.5f
                sonicY = r.bottom + 4
            }
        }

        if (groundY < Float.MAX_VALUE) {
            sonicY = groundY - 54f
            velY = 0f
            onGround = true
            jumping = false
        }

        if (sonicX < 10f) { sonicX = 10f; velX = 0f; groundSpeed = 0f }

        // Rings
        ringsList.forEach { ring ->
            if (ring.collected) return@forEach
            if (ring.scatter) {
                ring.x += ring.vx
                ring.y += ring.vy
                ring.vy += 0.4f
                ring.vx *= 0.98f
                if (ring.y > 700f) ring.collected = true
            }
            val dist = hypot(sonicX + 28f - ring.x, sonicY + 28f - ring.y)
            if (dist < 28f) {
                ring.collected = true
                rings++
                score += 10
            }
        }

        // Enemies
        enemies.forEach { e ->
            if (!e.alive) return@forEach
            e.x += e.vx
            e.timer++
            if (e.type == 0 && e.timer % 80 == 0) e.vx = -e.vx // Moto Bug turn
            if (e.type == 1) e.y += sin(e.timer * 0.08f) * 0.8f // Buzz Bomber float

            val dist = hypot(sonicX + 28f - e.x, sonicY + 28f - e.y)
            if (dist < 32f && hurtTimer == 0) {
                val isAttacking = !onGround && velY > 1f || isSpinDashing || abs(groundSpeed) > 7f
                if (isAttacking) {
                    e.alive = false
                    score += 100
                    velY = -8f
                } else if (!shield) {
                    takeDamage()
                }
            }
        }

        // Springs
        springs.forEach { s ->
            if (abs(sonicX + 28f - s.x) < 24f && abs(sonicY + 50f - s.y) < 20f && velY >= 0) {
                velY = s.power
                onGround = false
                jumping = true
            }
        }

        // Spikes
        spikes.forEach { s ->
            if (abs(sonicX + 28f - s.x) < 20f && abs(sonicY + 48f - s.y) < 16f && hurtTimer == 0 && !shield) {
                takeDamage()
            }
        }

        // Goal
        if (sonicX > goalX && !goalReached) {
            goalReached = true
            score += 1000 + rings * 100
        }

        if (onGround && abs(groundSpeed) < 0.1f && !upDown && !downDown && !isSpinDashing) idleTimer++ else idleTimer = 0

        // Camera
        val look = if (facingRight) 40f else -40f
        val targetX = sonicX - screenW * 0.28f / CAMERA_ZOOM + look
        camX += (targetX - camX) * 0.14f
        camX = max(0f, camX)
        val levelEnd = chunks.lastOrNull()?.x?.plus(400f) ?: 8000f
        camX = min(camX, levelEnd - screenW / CAMERA_ZOOM)

        timeFrame++
        if (timeFrame >= 60) { timeFrame = 0; timeSec++ }

        frameTick++
        val spd = abs(if (onGround) groundSpeed else velX)
        val delay = when {
            !onGround || isSpinDashing -> 2
            spd > 8f -> 2
            spd > 1.8f -> 3
            spd > 0.25f -> 5
            else -> 9
        }
        if (frameTick >= delay) {
            frameTick = 0
            val list = currentAnim()
            if (list.isNotEmpty()) frame = (frame + 1) % list.size
        }
    }

    private fun takeDamage() {
        if (hurtTimer > 0) return
        hurtTimer = 90
        if (rings > 0) {
            val lost = min(rings, 20)
            rings -= lost
            repeat(lost) {
                ringsList.add(Ring(
                    sonicX + 20f, sonicY + 20f,
                    Random.nextFloat() * 6f - 3f,
                    Random.nextFloat() * -8f - 2f,
                    scatter = true
                ))
            }
        } else {
            // Restart simple
            sonicX = 180f
            sonicY = chunks.firstOrNull()?.y?.minus(58f) ?: 200f
            velX = 0f; velY = 0f; groundSpeed = 0f
            rings = 0
        }
        velX = if (facingRight) -4f else 4f
        velY = -6f
        onGround = false
    }

    private fun currentAnim(): List<Bitmap> {
        return when {
            hurtTimer > 0 && animJump.isNotEmpty() -> animJump
            isSpinDashing || (!onGround && (jumping || abs(velY) > 1f)) && animJump.isNotEmpty() -> animJump
            isCrouching && animLookDown.isNotEmpty() -> animLookDown
            upDown && onGround && animLookUp.isNotEmpty() -> animLookUp
            abs(if (onGround) groundSpeed else velX) > 7.5f && animRun.isNotEmpty() -> animRun
            abs(if (onGround) groundSpeed else velX) > 0.3f && animWalk.isNotEmpty() -> animWalk
            idleTimer > 140 && animIdleLong.isNotEmpty() -> animIdleLong
            animIdle.isNotEmpty() -> animIdle
            else -> animWalk
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return
        c.drawColor(Color.rgb(48, 104, 200))

        c.save()
        val zx = screenW * 0.30f
        val zy = screenH * 0.46f
        c.translate(zx, zy)
        c.scale(CAMERA_ZOOM, CAMERA_ZOOM)
        c.translate(-zx, -zy)
        c.translate(-camX, -camY)

        // Ground base
        paint.color = Color.rgb(32, 128, 40)
        c.drawRect(0f, screenH - 40f, 20000f, screenH, paint)

        chunks.forEach { c.drawBitmap(it.bmp, it.x, it.y, paint) }

        // Rings
        paint.color = Color.YELLOW
        ringsList.filter { !it.collected }.forEach { r ->
            c.drawCircle(r.x, r.y, 10f, paint)
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 3f
            c.drawCircle(r.x, r.y, 10f, paint)
            paint.style = Paint.Style.FILL
        }

        // Springs
        paint.color = Color.RED
        springs.forEach { c.drawRect(it.x - 12f, it.y - 8f, it.x + 12f, it.y + 8f, paint) }

        // Spikes
        paint.color = Color.GRAY
        spikes.forEach { c.drawRect(it.x - 10f, it.y - 16f, it.x + 10f, it.y + 4f, paint) }

        // Enemies
        enemies.filter { it.alive }.forEach { e ->
            paint.color = if (e.type == 0) Color.rgb(180, 40, 40) else Color.rgb(40, 40, 180)
            c.drawRect(e.x - 18f, e.y - 16f, e.x + 18f, e.y + 16f, paint)
        }

        // Goal post
        paint.color = Color.rgb(255, 220, 0)
        c.drawRect(goalX, 300f, goalX + 16f, 560f, paint)
        if (goalReached) {
            c.save()
            c.rotate(goalSpin * 40f, goalX + 8f, 430f)
            c.drawRect(goalX - 20f, 420f, goalX + 36f, 440f, paint)
            c.restore()
        }

        // Sonic
        val list = currentAnim()
        if (list.isNotEmpty()) {
            var bmp = list[frame % list.size]
            if (!facingRight) {
                val m = Matrix().apply { preScale(-1f, 1f) }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            c.drawBitmap(bmp, sonicX, sonicY, paint)
        }

        c.restore()

        // HUD
        c.drawText("SCORE", 14f, 42f, hudPaint)
        c.drawText(score.toString().padStart(6), 140f, 42f, hudPaint)
        c.drawText("TIME", 14f, 78f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 140f, 78f, hudPaint)
        c.drawText("RINGS", 14f, 114f, hudPaint)
        c.drawText(rings.toString(), 140f, 114f, hudPaint)
        if (shield) c.drawText("SHIELD", 14f, 150f, hudPaint)
        if (superSpeedTimer > 0) c.drawText("SPEED", 14f, 180f, hudPaint)
        if (isSpinDashing) c.drawText("SPIN ${spinDashCharge.toInt()}", 14f, 210f, hudPaint)
        if (goalReached) {
            hudPaint.textSize = 48f
            c.drawText("ACT CLEAR!", screenW / 2 - 140f, screenH / 2, hudPaint)
            hudPaint.textSize = 32f
        }

        // Controls
        val dpadBmp = when {
            upDown -> dpadUp
            downDown -> dpadDown
            leftDown -> dpadLeft
            rightDown -> dpadRight
            else -> dpadNeutral
        }
        dpadBmp?.let { c.drawBitmap(it, null, dpadR, paint) }
        val jBmp = if (jumpDown) jumpPressed else jumpNeutral
        jBmp?.let { c.drawBitmap(it, null, jumpR, paint) }

        holder.unlockCanvasAndPost(c)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        leftDown = false; rightDown = false; upDown = false; downDown = false; jumpDown = false
        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) return true

        for (i in 0 until e.pointerCount) {
            val x = e.getX(i); val y = e.getY(i)
            if (dpadR.contains(x, y)) {
                val dx = x - dpadR.centerX()
                val dy = y - dpadR.centerY()
                if (abs(dx) > abs(dy) * 0.6f) {
                    if (dx < -6) leftDown = true
                    if (dx > 6) rightDown = true
                } else {
                    if (dy < -6) upDown = true
                    if (dy > 6) downDown = true
                }
            }
            if (jumpR.contains(x, y)) jumpDown = true
        }
        return true
    }
}
