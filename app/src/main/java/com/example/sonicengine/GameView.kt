package com.example.sonicengine

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sign

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private var thread: Thread? = null
    private var isPlaying = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var screenW = 0f
    private var screenH = 0f
    private var camX = 0f

    private var sonicX = 220f
    private var sonicY = 180f
    private var velX = 0f
    private var velY = 0f
    private var groundSpeed = 0f

    // Constantes originais do Sonic 1 escaladas
    private val ACCEL = 0.046875f * 14f
    private val DECEL = 0.5f * 6f
    private val FRICTION = 0.046875f * 12f
    private val TOP_SPEED = 6.0f * 2.1f
    private val GRAVITY = 0.21875f * 9f
    private val JUMP_FORCE = -6.5f * 3.2f
    private val AIR_ACCEL = 0.09375f * 5f
    private val JUMP_RELEASE = -4.0f * 2.8f

    private var facingRight = true
    private var onGround = false
    private var jumping = false
    private var jumpHeld = false
    private var idleTimer = 0

    private val SPRITE_SCALE = 2.15f
    private val CAMERA_ZOOM = 1.7f

    private var score = 0
    private var rings = 0
    private var timeSec = 0
    private var timeFrame = 0
    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 34f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(3f, 2f, 2f, Color.BLACK)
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
        val rect: RectF get() = RectF(x, y, x + bmp.width, y + bmp.height)
    }
    private val chunks = mutableListOf<Chunk>()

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
    }

    private fun loadBmp(path: String): Bitmap? {
        return try {
            val raw = BitmapFactory.decodeStream(context.assets.open(path))
            Bitmap.createScaledBitmap(raw, (raw.width * SPRITE_SCALE).toInt(), (raw.height * SPRITE_SCALE).toInt(), false)
        } catch (_: Exception) { null }
    }

    private fun loadFolder(folder: String, target: MutableList<Bitmap>) {
        try {
            val files = context.assets.list(folder)?.sorted() ?: return
            for (f in files) loadBmp("$folder/$f")?.let { target.add(it) }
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

        val chunkScale = 1.35f
        val bottomY = 580f
        val chunkW = 256f * chunkScale

        val heights = listOf(
            0f, 0f, 0f, 0f, 0f, 0f,
            -18f, -36f, -54f, -36f, -18f, 0f, 0f, 0f,
            -12f, -28f, -48f, -28f, -12f, 0f, 0f,
            0f, -22f, -44f, -66f, -44f, -22f, 0f, 0f, 0f, 0f
        )

        heights.forEachIndexed { i, hOff ->
            try {
                val idx = (i % 18) + 1
                val bmp = BitmapFactory.decodeStream(context.assets.open(String.format("chunks/chunk_%02d.png", idx)))
                val sc = Bitmap.createScaledBitmap(bmp, (bmp.width * chunkScale).toInt(), (bmp.height * chunkScale).toInt(), false)
                val x = i * (chunkW - 2f)
                val y = bottomY - sc.height + hOff
                chunks.add(Chunk(sc, x, y))
            } catch (_: Exception) {}
        }

        if (chunks.isNotEmpty()) {
            sonicX = 200f
            sonicY = chunks[0].y - 62f
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        val dpadSize = 175f
        val jumpSize = 140f
        val m = 14f
        dpadR = RectF(m, screenH - dpadSize - m, m + dpadSize, screenH - m)
        jumpR = RectF(screenW - jumpSize - m, screenH - jumpSize - m, screenW - m, screenH - m)
        isPlaying = true
        thread = Thread(this).apply { start() }
    }

    override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hgt: Int) {}
    override fun surfaceDestroyed(h: SurfaceHolder) {
        isPlaying = false
        thread?.join()
    }

    override fun run() {
        while (isPlaying) {
            update()
            draw()
            try { Thread.sleep(16) } catch (_: Exception) {}
        }
    }

    private fun update() {
        if (onGround) {
            if (leftDown && !rightDown) {
                if (groundSpeed > 0.15f) groundSpeed -= DECEL else groundSpeed -= ACCEL
                facingRight = false
            } else if (rightDown && !leftDown) {
                if (groundSpeed < -0.15f) groundSpeed += DECEL else groundSpeed += ACCEL
                facingRight = true
            } else {
                if (abs(groundSpeed) < FRICTION) groundSpeed = 0f
                else groundSpeed -= FRICTION * sign(groundSpeed)
            }
            groundSpeed = groundSpeed.coerceIn(-TOP_SPEED, TOP_SPEED)
            velX = groundSpeed
        } else {
            if (leftDown) velX -= AIR_ACCEL
            if (rightDown) velX += AIR_ACCEL
            velX = velX.coerceIn(-TOP_SPEED * 0.92f, TOP_SPEED * 0.92f)
            groundSpeed = velX
        }

        if (jumpDown && onGround && !jumping) {
            velY = JUMP_FORCE
            jumping = true
            onGround = false
            jumpHeld = true
        }
        if (!jumpDown) jumpHeld = false
        if (!onGround && !jumpHeld && velY < JUMP_RELEASE) velY = JUMP_RELEASE

        if (!onGround) velY += GRAVITY
        velY = min(velY, 15f)

        sonicX += velX
        sonicY += velY

        onGround = false
        val bodyL = sonicX + 12f
        val bodyR = sonicX + 46f
        val bodyT = sonicY + 6f
        val bodyB = sonicY + 54f
        var groundTop = Float.MAX_VALUE

        for (chunk in chunks) {
            val cr = chunk.rect
            if (bodyR > cr.left + 6 && bodyL < cr.right - 6) {
                if (bodyB >= cr.top - 6 && bodyB <= cr.top + 32 && velY >= 0f) {
                    if (cr.top < groundTop) groundTop = cr.top
                }
            }
            if (bodyB > cr.top + 18 && bodyT < cr.bottom - 8) {
                if (velX > 0 && bodyR > cr.left && bodyL < cr.left + 16) {
                    sonicX = cr.left - 48
                    velX = 0f
                    groundSpeed = 0f
                } else if (velX < 0 && bodyL < cr.right && bodyR > cr.right - 16) {
                    sonicX = cr.right + 2
                    velX = 0f
                    groundSpeed = 0f
                }
            }
        }

        if (groundTop < Float.MAX_VALUE) {
            sonicY = groundTop - 56f
            velY = 0f
            onGround = true
            jumping = false
        }

        if (sonicX < 8f) {
            sonicX = 8f
            velX = 0f
            groundSpeed = 0f
        }

        if (onGround && abs(groundSpeed) < 0.08f && !upDown && !downDown) idleTimer++ else idleTimer = 0

        val target = sonicX - screenW * 0.30f / CAMERA_ZOOM
        camX += (target - camX) * 0.16f
        camX = max(0f, camX)

        timeFrame++
        if (timeFrame >= 60) {
            timeFrame = 0
            timeSec++
        }

        frameTick++
        val spd = abs(if (onGround) groundSpeed else velX)
        val delay = when {
            !onGround -> 2
            spd > 7f -> 2
            spd > 1.5f -> 3
            spd > 0.2f -> 5
            else -> 8
        }
        if (frameTick >= delay) {
            frameTick = 0
            val list = currentAnim()
            if (list.isNotEmpty()) frame = (frame + 1) % list.size
        }
    }

    private fun currentAnim(): List<Bitmap> {
        return when {
            !onGround && animJump.isNotEmpty() -> animJump
            upDown && animLookUp.isNotEmpty() -> animLookUp
            downDown && animLookDown.isNotEmpty() -> animLookDown
            abs(if (onGround) groundSpeed else velX) > 6.5f && animRun.isNotEmpty() -> animRun
            abs(if (onGround) groundSpeed else velX) > 0.2f && animWalk.isNotEmpty() -> animWalk
            idleTimer > 120 && animIdleLong.isNotEmpty() -> animIdleLong
            animIdle.isNotEmpty() -> animIdle
            else -> animWalk
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return

        c.drawColor(Color.rgb(56, 112, 208))

        c.save()
        val zx = screenW * 0.32f
        val zy = screenH * 0.48f
        c.translate(zx, zy)
        c.scale(CAMERA_ZOOM, CAMERA_ZOOM)
        c.translate(-zx, -zy)
        c.translate(-camX, 0f)

        paint.color = Color.rgb(28, 140, 28)
        c.drawRect(0f, screenH - 50f, 18000f, screenH, paint)

        for (chunk in chunks) c.drawBitmap(chunk.bmp, chunk.x, chunk.y, paint)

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

        c.drawText("SCORE", 16f, 46f, hudPaint)
        c.drawText(score.toString().padStart(6), 145f, 46f, hudPaint)
        c.drawText("TIME", 16f, 84f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 145f, 84f, hudPaint)
        c.drawText("RINGS", 16f, 122f, hudPaint)
        c.drawText(rings.toString(), 145f, 122f, hudPaint)

        val dpadBmp = when {
            upDown -> dpadUp
            downDown -> dpadDown
            leftDown -> dpadLeft
            rightDown -> dpadRight
            else -> dpadNeutral
        }
        dpadBmp?.let { c.drawBitmap(it, null, dpadR, paint) }

        val jumpBmp = if (jumpDown) jumpPressed else jumpNeutral
        jumpBmp?.let { c.drawBitmap(it, null, jumpR, paint) }

        holder.unlockCanvasAndPost(c)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        leftDown = false
        rightDown = false
        upDown = false
        downDown = false
        jumpDown = false

        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) return true

        for (i in 0 until e.pointerCount) {
            val x = e.getX(i)
            val y = e.getY(i)
            if (dpadR.contains(x, y)) {
                val dx = x - dpadR.centerX()
                val dy = y - dpadR.centerY()
                if (abs(dx) > abs(dy) * 0.55f) {
                    if (dx < -8) leftDown = true
                    if (dx > 8) rightDown = true
                } else {
                    if (dy < -8) upDown = true
                    if (dy > 8) downDown = true
                }
            }
            if (jumpR.contains(x, y)) jumpDown = true
        }
        return true
    }
}
