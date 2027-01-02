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
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var screenW = 0f
    private var screenH = 0f
    private var camX = 0f
    private var camY = 0f

    private var sonicX = 300f
    private var sonicY = 200f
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

    private data class Ring(var x: Float, var y: Float, var vx: Float = 0f, var vy: Float = 0f, var collected: Boolean = false, var scatter: Boolean = false, var anim: Int = 0)
    private val ringsList = mutableListOf<Ring>()
    private val ringFrames = mutableListOf<Bitmap>()

    private data class Enemy(var x: Float, var y: Float, var vx: Float, var type: Int, var alive: Boolean = true, var timer: Int = 0)
    private val enemies = mutableListOf<Enemy>()

    private data class Spring(val x: Float, val y: Float, val power: Float = -22f)
    private val springs = mutableListOf<Spring>()

    private data class Spike(val x: Float, val y: Float)
    private val spikes = mutableListOf<Spike>()

    private var goalX = 0f
    private var goalReached = false
    private var goalSpin = 0f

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

    /** Remove fundo usando a cor do canto superior esquerdo como chave */
    private fun makeTransparent(src: Bitmap, tolerance: Int = 42): Bitmap {
        val w = src.width
        val h = src.height
        if (w == 0 || h == 0) return src
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)

        val key = pixels[0]
        val kr = Color.red(key)
        val kg = Color.green(key)
        val kb = Color.blue(key)

        for (i in pixels.indices) {
            val c = pixels[i]
            val r = Color.red(c)
            val g = Color.green(c)
            val b = Color.blue(c)
            val dist = abs(r - kr) + abs(g - kg) + abs(b - kb)
            if (dist < tolerance || (r < 35 && g < 35 && b < 35)) {
                pixels[i] = Color.TRANSPARENT
            }
        }
        out.setPixels(pixels, 0, w, 0, 0, w, h)
        return out
    }

    private fun loadBmp(path: String, scale: Float = SPRITE_SCALE, removeBg: Boolean = true): Bitmap? {
        return try {
            val opts = BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 }
            var raw = BitmapFactory.decodeStream(context.assets.open(path), null, opts) ?: return null
            if (removeBg) raw = makeTransparent(raw)
            Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt().coerceAtLeast(1), (raw.height * scale).toInt().coerceAtLeast(1), false)
        } catch (_: Exception) { null }
    }

    private fun loadFolder(folder: String, target: MutableList<Bitmap>, removeBg: Boolean = true) {
        try {
            context.assets.list(folder)?.sorted()?.forEach { f ->
                loadBmp("$folder/$f", removeBg = removeBg)?.let { target.add(it) }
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

        // Tenta carregar frames de anel se existirem
        loadFolder("sprites/rings", ringFrames)
        if (ringFrames.isEmpty()) loadFolder("animacoes/rings", ringFrames)

        try {
            dpadNeutral = loadBmp("controles/dpad_neutral.png", scale = 1f, removeBg = true)
            dpadUp = loadBmp("controles/dpad_up.png", scale = 1f, removeBg = true)
            dpadDown = loadBmp("controles/dpad_down.png", scale = 1f, removeBg = true)
            dpadLeft = loadBmp("controles/dpad_left.png", scale = 1f, removeBg = true)
            dpadRight = loadBmp("controles/dpad_right.png", scale = 1f, removeBg = true)
            jumpNeutral = loadBmp("controles/jump_neutral.png", scale = 1f, removeBg = true)
            jumpPressed = loadBmp("controles/jump_pressed.png", scale = 1f, removeBg = true)
        } catch (_: Exception) {}
    }

    private fun buildLevel() {
        val chunkScale = 1.42f
        val bottomY = 580f
        val chunkW = 256f * chunkScale

        val heights = listOf(0f,0f,0f,0f,-16f,-32f,-48f,-32f,-16f,0f,0f,-20f,-40f,-60f,-40f,-20f,0f,0f,0f,0f,0f,-12f,-28f,-48f,-28f,-12f,0f,0f,0f)

        heights.forEachIndexed { i, h ->
            try {
                val idx = (i % 16) + 1
                val path = String.format("chunks/chunk_%02d.png", idx)
                val bmp = loadBmp(path, scale = chunkScale, removeBg = true) ?: return@forEachIndexed
                val x = i * (chunkW - 4f)
                val y = bottomY - bmp.height + h
                chunks.add(Chunk(bmp, x, y))
            } catch (_: Exception) {}
        }

        // Anéis
        for (i in 0 until 35) {
            ringsList.add(Ring(450f + i * 200f, 420f - (i % 4) * 18f))
        }

        // Inimigos
        enemies.add(Enemy(1000f, 460f, 1.1f, 0))
        enemies.add(Enemy(1700f, 400f, -0.9f, 0))
        enemies.add(Enemy(2500f, 340f, 0.5f, 1))
        enemies.add(Enemy(3300f, 280f, -0.45f, 1))

        springs.add(Spring(1300f, 490f))
        springs.add(Spring(2900f, 420f, -24f))
        spikes.add(Spike(800f, 540f))
        spikes.add(Spike(1900f, 480f))

        goalX = chunks.lastOrNull()?.x?.plus(220f) ?: 5000f

        // Spawn em cima do primeiro chunk, já no chão
        if (chunks.isNotEmpty()) {
            val first = chunks[0]
            sonicX = first.x + 60f
            sonicY = first.y - 58f
            onGround = true
            velY = 0f
            velX = 0f
            groundSpeed = 0f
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
            val sleep = 16L - (System.currentTimeMillis() - start)
            if (sleep > 0) try { Thread.sleep(sleep) } catch (_: Exception) {}
        }
    }

    private fun update() {
        if (goalReached) { goalSpin += 0.15f; return }
        if (hurtTimer > 0) hurtTimer--
        if (superSpeedTimer > 0) superSpeedTimer--

        val topSpd = if (superSpeedTimer > 0) TOP_SPEED * 1.45f else TOP_SPEED

        isCrouching = downDown && onGround && abs(groundSpeed) < 0.4f && !isSpinDashing

        if (isSpinDashing) {
            if (jumpDown && onGround) {
                spinDashCharge = min(spinDashCharge + 0.35f, SPIN_DASH_MAX)
            } else {
                groundSpeed = if (facingRight) spinDashCharge else -spinDashCharge
                isSpinDashing = false
                spinDashCharge = 0f
            }
        } else if (onGround) {
            if (downDown && jumpDown && abs(groundSpeed) < 0.5f) {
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

        // Colisão melhorada
        onGround = false
        val bodyL = sonicX + 16f
        val bodyR = sonicX + 42f
        val bodyB = sonicY + 54f
        val bodyT = sonicY + 6f
        var groundY = Float.MAX_VALUE

        for (ch in chunks) {
            val r = ch.rect
            if (bodyR > r.left + 8 && bodyL < r.right - 8) {
                if (bodyB >= r.top - 2 && bodyB <= r.top + 36 && velY >= -1f) {
                    if (r.top < groundY) groundY = r.top
                }
            }
            if (bodyB > r.top + 20 && bodyT < r.bottom - 10) {
                if (velX > 0 && bodyR > r.left && bodyL < r.left + 22) {
                    sonicX = r.left - 44
                    velX = 0f; groundSpeed = 0f
                } else if (velX < 0 && bodyL < r.right && bodyR > r.right - 22) {
                    sonicX = r.right + 2
                    velX = 0f; groundSpeed = 0f
                }
            }
            if (velY < 0 && bodyR > r.left + 10 && bodyL < r.right - 10 && bodyT < r.bottom && bodyT > r.bottom - 24) {
                velY = 0.5f
                sonicY = r.bottom + 2
            }
        }

        if (groundY < Float.MAX_VALUE) {
            sonicY = groundY - 56f
            velY = 0f
            onGround = true
            jumping = false
        }

        if (sonicX < 20f) { sonicX = 20f; velX = 0f; groundSpeed = 0f }

        // Anéis
        ringsList.forEach { ring ->
            if (ring.collected) return@forEach
            ring.anim = (ring.anim + 1) % 60
            if (ring.scatter) {
                ring.x += ring.vx
                ring.y += ring.vy
                ring.vy += 0.38f
                ring.vx *= 0.98f
                if (ring.y > 750f) ring.collected = true
            }
            if (hypot(sonicX + 28f - ring.x, sonicY + 28f - ring.y) < 26f) {
                ring.collected = true
                rings++
                score += 10
            }
        }

        enemies.forEach { e ->
            if (!e.alive) return@forEach
            e.x += e.vx
            e.timer++
            if (e.type == 0 && e.timer % 90 == 0) e.vx = -e.vx
            if (e.type == 1) e.y += sin(e.timer * 0.07f) * 0.7f

            if (hypot(sonicX + 28f - e.x, sonicY + 28f - e.y) < 30f && hurtTimer == 0) {
                val attacking = !onGround && velY > 0.5f || isSpinDashing || abs(groundSpeed) > 6.5f
                if (attacking) {
                    e.alive = false
                    score += 100
                    velY = -7.5f
                } else if (!shield) {
                    takeDamage()
                }
            }
        }

        springs.forEach { s ->
            if (abs(sonicX + 28f - s.x) < 22f && abs(sonicY + 50f - s.y) < 18f && velY >= 0) {
                velY = s.power
                onGround = false
                jumping = true
            }
        }

        spikes.forEach { s ->
            if (abs(sonicX + 28f - s.x) < 18f && abs(sonicY + 48f - s.y) < 14f && hurtTimer == 0 && !shield) {
                takeDamage()
            }
        }

        if (sonicX > goalX && !goalReached) {
            goalReached = true
            score += 1000 + rings * 100
        }

        if (onGround && abs(groundSpeed) < 0.1f && !upDown && !downDown && !isSpinDashing) idleTimer++ else idleTimer = 0

        val look = if (facingRight) 50f else -50f
        val targetX = sonicX - screenW * 0.26f / CAMERA_ZOOM + look
        camX += (targetX - camX) * 0.13f
        camX = max(0f, camX)
        val levelEnd = chunks.lastOrNull()?.x?.plus(500f) ?: 9000f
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
        hurtTimer = 100
        if (rings > 0) {
            val lost = min(rings, 18)
            rings -= lost
            repeat(lost) {
                ringsList.add(Ring(sonicX + 20f, sonicY + 20f, Random.nextFloat() * 7f - 3.5f, Random.nextFloat() * -9f - 1f, scatter = true))
            }
        } else {
            sonicX = chunks.firstOrNull()?.x?.plus(40f) ?: 200f
            sonicY = chunks.firstOrNull()?.y?.minus(70f) ?: 200f
            velX = 0f; velY = 0f; groundSpeed = 0f
            rings = 0
        }
        velX = if (facingRight) -5f else 5f
        velY = -7f
        onGround = false
    }

    private fun currentAnim(): List<Bitmap> = when {
        hurtTimer > 0 && animJump.isNotEmpty() -> animJump
        (isSpinDashing || (!onGround && (jumping || abs(velY) > 1f))) && animJump.isNotEmpty() -> animJump
        isCrouching && animLookDown.isNotEmpty() -> animLookDown
        upDown && onGround && animLookUp.isNotEmpty() -> animLookUp
        abs(if (onGround) groundSpeed else velX) > 7.5f && animRun.isNotEmpty() -> animRun
        abs(if (onGround) groundSpeed else velX) > 0.3f && animWalk.isNotEmpty() -> animWalk
        idleTimer > 140 && animIdleLong.isNotEmpty() -> animIdleLong
        animIdle.isNotEmpty() -> animIdle
        else -> animWalk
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

        paint.color = Color.rgb(32, 128, 40)
        c.drawRect(0f, screenH - 30f, 25000f, screenH + 50f, paint)

        chunks.forEach { c.drawBitmap(it.bmp, it.x, it.y, paint) }

        // Anéis
        ringsList.filter { !it.collected }.forEach { r ->
            if (ringFrames.isNotEmpty()) {
                val f = ringFrames[(r.anim / 6) % ringFrames.size]
                c.drawBitmap(f, r.x - f.width / 2f, r.y - f.height / 2f, paint)
            } else {
                paint.color = Color.YELLOW
                paint.style = Paint.Style.STROKE
                paint.strokeWidth = 3.5f
                c.drawCircle(r.x, r.y, 11f, paint)
                paint.style = Paint.Style.FILL
                paint.color = Color.argb(180, 255, 220, 0)
                c.drawCircle(r.x, r.y, 7f, paint)
            }
        }

        // Molas
        paint.color = Color.rgb(220, 40, 40)
        springs.forEach { c.drawRect(it.x - 14f, it.y - 10f, it.x + 14f, it.y + 10f, paint) }

        // Espinhos
        paint.color = Color.rgb(160, 160, 160)
        spikes.forEach {
            val path = Path().apply {
                moveTo(it.x - 12f, it.y + 6f)
                lineTo(it.x, it.y - 18f)
                lineTo(it.x + 12f, it.y + 6f)
                close()
            }
            c.drawPath(path, paint)
        }

        // Inimigos
        enemies.filter { it.alive }.forEach { e ->
            paint.color = if (e.type == 0) Color.rgb(200, 50, 50) else Color.rgb(50, 80, 200)
            c.drawRoundRect(e.x - 20f, e.y - 16f, e.x + 20f, e.y + 16f, 6f, 6f, paint)
        }

        // Goal
        paint.color = Color.rgb(255, 210, 40)
        c.drawRect(goalX, 280f, goalX + 14f, 540f, paint)
        if (goalReached) {
            c.save()
            c.rotate(goalSpin * 45f, goalX + 7f, 410f)
            c.drawRect(goalX - 24f, 400f, goalX + 38f, 422f, paint)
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
        if (shield) c.drawText("SHIELD", 14f, 148f, hudPaint)
        if (isSpinDashing) c.drawText("SPIN ${spinDashCharge.toInt()}", 14f, 178f, hudPaint)
        if (goalReached) {
            hudPaint.textSize = 46f
            c.drawText("ACT CLEAR!", screenW / 2 - 130f, screenH / 2, hudPaint)
            hudPaint.textSize = 32f
        }

        // Controles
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
