package com.example.sonicengine

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.sign

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private var thread: Thread? = null
    private var isPlaying = false
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG)
    private var screenW = 0f
    private var screenH = 0f

    private var camX = 0f

    private var sonicX = 200f
    private var sonicY = 400f
    private var velX = 0f
    private var velY = 0f
    private val ACCEL = 0.42f
    private val DECEL = 2.0f
    private val FRICTION = 0.32f
    private val TOP_SPEED = 8.2f
    private val GRAVITY = 0.92f
    private val JUMP_FORCE = -14.2f
    private val AIR_ACCEL = 0.16f
    private val JUMP_CUTOFF = -5f
    private var facingRight = true
    private var onGround = false
    private var jumping = false
    private var jumpHeld = false
    private var idleTimer = 0

    private val SPRITE_SCALE = 2.1f

    private var score = 0
    private var rings = 0
    private var timeSec = 0
    private var timeFrame = 0
    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 40f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(4f, 2f, 2f, Color.BLACK)
    }

    // Animações específicas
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

    // Controles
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
            for (f in files) {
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

        // Controles (sem escala extra)
        try {
            dpadNeutral = BitmapFactory.decodeStream(context.assets.open("controles/dpad_neutral.png"))
            dpadUp = BitmapFactory.decodeStream(context.assets.open("controles/dpad_up.png"))
            dpadDown = BitmapFactory.decodeStream(context.assets.open("controles/dpad_down.png"))
            dpadLeft = BitmapFactory.decodeStream(context.assets.open("controles/dpad_left.png"))
            dpadRight = BitmapFactory.decodeStream(context.assets.open("controles/dpad_right.png"))
            jumpNeutral = BitmapFactory.decodeStream(context.assets.open("controles/jump_neutral.png"))
            jumpPressed = BitmapFactory.decodeStream(context.assets.open("controles/jump_pressed.png"))
        } catch (_: Exception) {}

        // Chunks
        val positions = listOf(0f to 0f, 900f to -30f, 1600f to 15f, 2400f to -60f, 3200f to 5f, 4000f to -20f)
        positions.forEachIndexed { i, (px, off) ->
            try {
                val bmp = BitmapFactory.decodeStream(context.assets.open(String.format("chunks/chunk_%02d.png", (i % 20) + 1)))
                val sc = Bitmap.createScaledBitmap(bmp, (bmp.width * 1.05f).toInt(), (bmp.height * 1.05f).toInt(), false)
                chunks.add(Chunk(sc, px, 580f - sc.height + off))
            } catch (_: Exception) {}
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        val dpadSize = 180f
        val jumpSize = 150f
        val m = 20f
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

    private fun getSonicRect(): RectF {
        val w = (animIdle.firstOrNull()?.width ?: 50).toFloat()
        val h = (animIdle.firstOrNull()?.height ?: 50).toFloat()
        return RectF(sonicX, sonicY, sonicX + w, sonicY + h)
    }

    private fun update() {
        if (onGround) {
            if (leftDown && !rightDown) {
                if (velX > 0) velX -= DECEL else velX -= ACCEL
                facingRight = false
            } else if (rightDown && !leftDown) {
                if (velX < 0) velX += DECEL else velX += ACCEL
                facingRight = true
            } else {
                if (abs(velX) < FRICTION) velX = 0f else velX -= FRICTION * sign(velX)
            }
            velX = velX.coerceIn(-TOP_SPEED, TOP_SPEED)
        } else {
            if (leftDown) velX -= AIR_ACCEL
            if (rightDown) velX += AIR_ACCEL
            velX = velX.coerceIn(-TOP_SPEED, TOP_SPEED)
        }

        if (jumpDown && onGround && !jumping) {
            velY = JUMP_FORCE
            jumping = true
            onGround = false
            jumpHeld = true
        }
        if (!jumpDown) jumpHeld = false
        if (jumping && !jumpHeld && velY < JUMP_CUTOFF) velY = JUMP_CUTOFF

        if (!onGround) velY += GRAVITY

        sonicX += velX
        sonicY += velY

        onGround = false
        val sonic = getSonicRect()
        for (chunk in chunks) {
            val cr = chunk.rect
            if (RectF.intersects(sonic, cr)) {
                if (velY >= 0 && sonic.bottom - velY <= cr.top + 18) {
                    sonicY = cr.top - sonic.height()
                    velY = 0f
                    onGround = true
                    jumping = false
                } else if (velX > 0 && sonic.right - velX <= cr.left + 6) {
                    sonicX = cr.left - sonic.width()
                    velX = 0f
                } else if (velX < 0 && sonic.left - velX >= cr.right - 6) {
                    sonicX = cr.right
                    velX = 0f
                }
            }
        }

        val baseGround = screenH - 100f
        if (sonicY + sonic.height() > baseGround) {
            sonicY = baseGround - sonic.height()
            velY = 0f
            onGround = true
            jumping = false
        }

        if (sonicX < 20f) sonicX = 20f

        // Idle timer
        if (onGround && abs(velX) < 0.1f && !upDown && !downDown) idleTimer++ else idleTimer = 0

        val target = sonicX - screenW * 0.38f
        camX += (target - camX) * 0.16f
        camX = max(0f, camX)

        timeFrame++
        if (timeFrame >= 60) {
            timeFrame = 0
            timeSec++
        }

        frameTick++
        val speed = abs(velX)
        val delay = when {
            !onGround -> 3
            speed > 5.5f -> 2
            speed > 1.5f -> 3
            speed > 0.2f -> 5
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
            !onGround -> animJump
            upDown -> animLookUp
            downDown -> animLookDown
            abs(velX) > 5.5f -> animRun
            abs(velX) > 0.3f -> animWalk
            idleTimer > 180 -> animIdleLong
            else -> animIdle
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return

        c.drawColor(Color.rgb(56, 112, 208))

        c.save()
        c.translate(-camX, 0f)

        paint.color = Color.rgb(30, 145, 30)
        c.drawRect(0f, screenH - 85f, camX + screenW + 2500f, screenH, paint)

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

        // HUD
        c.drawText("SCORE", 24f, 55f, hudPaint)
        c.drawText(score.toString().padStart(6), 170f, 55f, hudPaint)
        c.drawText("TIME", 24f, 100f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 170f, 100f, hudPaint)
        c.drawText("RINGS", 24f, 145f, hudPaint)
        c.drawText(rings.toString(), 170f, 145f, hudPaint)

        // D-pad
        val dpadBmp = when {
            upDown -> dpadUp
            downDown -> dpadDown
            leftDown -> dpadLeft
            rightDown -> dpadRight
            else -> dpadNeutral
        }
        dpadBmp?.let { c.drawBitmap(it, null, dpadR, paint) }

        // Pulo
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

        for (i in 0 until e.pointerCount) {
            val x = e.getX(i)
            val y = e.getY(i)
            if (dpadR.contains(x, y)) {
                val cx = dpadR.centerX()
                val cy = dpadR.centerY()
                val dx = x - cx
                val dy = y - cy
                if (abs(dx) > abs(dy)) {
                    if (dx < 0) leftDown = true else rightDown = true
                } else {
                    if (dy < 0) upDown = true else downDown = true
                }
            }
            if (jumpR.contains(x, y)) jumpDown = true
        }
        return true
    }
}
