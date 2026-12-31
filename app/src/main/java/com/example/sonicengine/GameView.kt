package com.example.sonicengine

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sign

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private var thread: Thread? = null
    private var isPlaying = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var screenW = 0f
    private var screenH = 0f

    private var camX = 0f

    private var sonicX = 180f
    private var sonicY = 0f
    private var velX = 0f
    private var velY = 0f
    private var groundSpeed = 0f
    private var angle = 0f

    // Constantes clássicas do Sonic 1 (escaladas)
    private val ACCEL = 0.046875f * 12f
    private val DECEL = 0.5f * 7f
    private val FRICTION = 0.046875f * 10f
    private val TOP_SPEED = 6.0f * 1.9f
    private val GRAVITY = 0.21875f * 8.5f
    private val JUMP_FORCE = -6.5f * 3.0f
    private val AIR_ACCEL = 0.09375f * 5f
    private val JUMP_CUTOFF = -4.2f
    private val SLOPE_FACTOR = 0.125f * 5f

    private var facingRight = true
    private var onGround = false
    private var jumping = false
    private var jumpHeld = false
    private var idleTimer = 0

    private val SPRITE_SCALE = 2.4f
    private val CAMERA_ZOOM = 1.65f

    private var score = 0
    private var rings = 0
    private var timeSec = 0
    private var timeFrame = 0
    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 38f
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
            Bitmap.createScaledBitmap(
                raw,
                (raw.width * SPRITE_SCALE).toInt(),
                (raw.height * SPRITE_SCALE).toInt(),
                false
            )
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

        // Chunks alinhados pela base (bottom)
        val chunkScale = 1.45f
        val bottomY = 680f          // linha da base de todos os chunks
        val chunkW = 256f * chunkScale

        val heights = listOf(
            0f, 0f, 0f, 0f, -20f, -40f, -20f, 0f, 0f, 0f,
            -15f, -40f, -65f, -40f, -15f, 0f, 0f,
            -10f, -30f, -50f, -30f, -10f, 0f,
            -25f, -55f, -85f, -55f, -25f, 0f, 0f,
            0f, -20f, -40f, -20f, 0f, 0f,
            -10f, -35f, -60f, -35f, -10f, 0f, 0f, 0f
        )

        heights.forEachIndexed { i, hOff ->
            try {
                val chunkIndex = (i % 54) + 1
                val bmp = BitmapFactory.decodeStream(
                    context.assets.open(String.format("chunks/chunk_%02d.png", chunkIndex))
                )
                val sc = Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * chunkScale).toInt(),
                    (bmp.height * chunkScale).toInt(),
                    false
                )
                val x = i * (chunkW - 2f)
                // Alinha pela base
                val y = bottomY - sc.height + hOff
                chunks.add(Chunk(sc, x, y))
            } catch (_: Exception) {}
        }

        // Sonic nasce em cima do primeiro chunk, bem visível
        if (chunks.isNotEmpty()) {
            sonicX = 160f
            sonicY = chunks[0].y - 70f
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        val dpadSize = 190f
        val jumpSize = 155f
        val m = 18f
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
        // Física estilo Sonic 1 com Ground Speed
        if (onGround) {
            if (leftDown && !rightDown) {
                if (groundSpeed > 0.2f) groundSpeed -= DECEL else groundSpeed -= ACCEL
                facingRight = false
            } else if (rightDown && !leftDown) {
                if (groundSpeed < -0.2f) groundSpeed += DECEL else groundSpeed += ACCEL
                facingRight = true
            } else {
                if (abs(groundSpeed) < FRICTION) groundSpeed = 0f
                else groundSpeed -= FRICTION * sign(groundSpeed)
            }
            groundSpeed -= SLOPE_FACTOR * sin(angle)
            groundSpeed = groundSpeed.coerceIn(-TOP_SPEED, TOP_SPEED)
            velX = groundSpeed * cos(angle)
            velY = groundSpeed * -sin(angle)
        } else {
            if (leftDown) velX -= AIR_ACCEL
            if (rightDown) velX += AIR_ACCEL
            velX = velX.coerceIn(-TOP_SPEED * 0.95f, TOP_SPEED * 0.95f)
            velY += GRAVITY
        }

        if (jumpDown && onGround && !jumping) {
            velY = JUMP_FORCE
            jumping = true
            onGround = false
            jumpHeld = true
            groundSpeed = velX
        }
        if (!jumpDown) jumpHeld = false
        if (jumping && !jumpHeld && velY < JUMP_CUTOFF) velY = JUMP_CUTOFF

        velY = min(velY, 16f)
        sonicX += velX
        sonicY += velY

        // Sensores de chão (A/B) + paredes (E/F)
        onGround = false
        angle = 0f
        val feetL = sonicX + 14f
        val feetR = sonicX + 46f
        val feetY = sonicY + 58f

        var bestY = Float.MAX_VALUE
        for (chunk in chunks) {
            val cr = chunk.rect
            if ((feetL in cr.left..cr.right || feetR in cr.left..cr.right) &&
                feetY >= cr.top - 22 && feetY <= cr.top + 35) {
                if (cr.top < bestY) bestY = cr.top
            }
            val body = RectF(sonicX + 10, sonicY + 12, sonicX + 50, sonicY + 54)
            if (RectF.intersects(body, cr)) {
                if (velX > 0 && body.right - velX <= cr.left + 5) {
                    sonicX = cr.left - 52
                    velX = 0f
                    groundSpeed = 0f
                } else if (velX < 0 && body.left - velX >= cr.right - 5) {
                    sonicX = cr.right + 2
                    velX = 0f
                    groundSpeed = 0f
                }
            }
        }

        if (bestY < Float.MAX_VALUE && velY >= -1.5f) {
            sonicY = bestY - 58f
            velY = 0f
            onGround = true
            jumping = false
            // Ângulo da rampa
            val mid = (feetL + feetR) / 2
            var lH = bestY
            var rH = bestY
            for (c in chunks) {
                if (c.x + 50 < mid && c.x + c.bmp.width > mid - 70) lH = min(lH, c.y)
                if (c.x < mid + 70 && c.x + c.bmp.width - 50 > mid) rH = min(rH, c.y)
            }
            angle = ((rH - lH) / 90f).coerceIn(-0.75f, 0.75f)
        }

        val baseGround = screenH - 90f
        if (sonicY + 58 > baseGround) {
            sonicY = baseGround - 58
            velY = 0f
            onGround = true
            jumping = false
            angle = 0f
        }

        if (sonicX < 10f) sonicX = 10f
        if (onGround && abs(groundSpeed) < 0.12f && !upDown && !downDown) idleTimer++ else idleTimer = 0

        val target = sonicX - (screenW * 0.35f) / CAMERA_ZOOM
        camX += (target - camX) * 0.18f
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
            spd > 6f -> 2
            spd > 1.4f -> 3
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
            abs(if (onGround) groundSpeed else velX) > 5.5f && animRun.isNotEmpty() -> animRun
            abs(if (onGround) groundSpeed else velX) > 0.25f && animWalk.isNotEmpty() -> animWalk
            idleTimer > 140 && animIdleLong.isNotEmpty() -> animIdleLong
            animIdle.isNotEmpty() -> animIdle
            else -> animWalk
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return

        c.drawColor(Color.rgb(56, 112, 208))

        c.save()
        val zoomCenterX = screenW * 0.38f
        val zoomCenterY = screenH * 0.55f
        c.translate(zoomCenterX, zoomCenterY)
        c.scale(CAMERA_ZOOM, CAMERA_ZOOM)
        c.translate(-zoomCenterX, -zoomCenterY)
        c.translate(-camX, 0f)

        paint.color = Color.rgb(28, 140, 28)
        c.drawRect(0f, screenH - 75f, 25000f, screenH, paint)

        for (chunk in chunks) {
            c.drawBitmap(chunk.bmp, chunk.x, chunk.y, paint)
        }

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

        c.drawText("SCORE", 20f, 50f, hudPaint)
        c.drawText(score.toString().padStart(6), 155f, 50f, hudPaint)
        c.drawText("TIME", 20f, 92f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 155f, 92f, hudPaint)
        c.drawText("RINGS", 20f, 134f, hudPaint)
        c.drawText(rings.toString(), 155f, 134f, hudPaint)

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

        val action = e.actionMasked
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) return true

        for (i in 0 until e.pointerCount) {
            val x = e.getX(i)
            val y = e.getY(i)
            if (dpadR.contains(x, y)) {
                val cx = dpadR.centerX()
                val cy = dpadR.centerY()
                val dx = x - cx
                val dy = y - cy
                if (abs(dx) > abs(dy) * 0.65f) {
                    if (dx < -12) leftDown = true
                    if (dx > 12) rightDown = true
                } else {
                    if (dy < -12) upDown = true
                    if (dy > 12) downDown = true
                }
            }
            if (jumpR.contains(x, y)) jumpDown = true
        }
        return true
    }
}
