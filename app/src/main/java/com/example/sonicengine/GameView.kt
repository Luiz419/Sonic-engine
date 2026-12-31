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

    private var sonicX = 200f
    private var sonicY = 200f
    private var velX = 0f
    private var velY = 0f

    // Física controlada
    private val ACCEL = 0.42f
    private val DECEL = 1.8f
    private val FRICTION = 0.55f
    private val TOP_SPEED = 6.5f
    private val GRAVITY = 1.35f
    private val JUMP_FORCE = -14.5f
    private val AIR_ACCEL = 0.08f
    private val JUMP_CUTOFF = -5f

    private var facingRight = true
    private var onGround = false
    private var jumping = false
    private var jumpHeld = false
    private var idleTimer = 0

    private val SPRITE_SCALE = 2.2f
    private val CAMERA_ZOOM = 1.55f

    private var score = 0
    private var rings = 0
    private var timeSec = 0
    private var timeFrame = 0
    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 36f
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

        // Mapa de teste: reto com algumas rampas
        val chunkScale = 1.4f
        val bottomY = 620f
        val chunkW = 256f * chunkScale

        // Alturas: 0 = plano, negativo = mais alto (rampa subindo)
        val heights = listOf(
            0f, 0f, 0f, 0f, 0f,
            -20f, -40f, -60f, -40f, -20f, 0f, 0f, 0f,
            -15f, -35f, -55f, -35f, -15f, 0f, 0f,
            0f, -25f, -50f, -75f, -50f, -25f, 0f, 0f, 0f,
            0f, 0f, -20f, -40f, -20f, 0f, 0f, 0f, 0f
        )

        heights.forEachIndexed { i, hOff ->
            try {
                val idx = (i % 20) + 1
                val bmp = BitmapFactory.decodeStream(
                    context.assets.open(String.format("chunks/chunk_%02d.png", idx))
                )
                val sc = Bitmap.createScaledBitmap(
                    bmp,
                    (bmp.width * chunkScale).toInt(),
                    (bmp.height * chunkScale).toInt(),
                    false
                )
                val x = i * (chunkW - 1f)
                val y = bottomY - sc.height + hOff
                chunks.add(Chunk(sc, x, y))
            } catch (_: Exception) {}
        }

        // Sonic nasce em cima do primeiro chunk
        if (chunks.isNotEmpty()) {
            sonicX = 180f
            sonicY = chunks[0].y - 65f
        }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        val dpadSize = 180f
        val jumpSize = 145f
        val m = 16f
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
        // Movimento
        if (onGround) {
            if (leftDown && !rightDown) {
                if (velX > 0.1f) velX -= DECEL else velX -= ACCEL
                facingRight = false
            } else if (rightDown && !leftDown) {
                if (velX < -0.1f) velX += DECEL else velX += ACCEL
                facingRight = true
            } else {
                if (abs(velX) < FRICTION) velX = 0f
                else velX -= FRICTION * sign(velX)
            }
            velX = velX.coerceIn(-TOP_SPEED, TOP_SPEED)
        } else {
            if (leftDown) velX -= AIR_ACCEL
            if (rightDown) velX += AIR_ACCEL
            velX = velX.coerceIn(-TOP_SPEED * 0.9f, TOP_SPEED * 0.9f)
        }

        // Pulo corrigido
        if (jumpDown && onGround && !jumping) {
            velY = JUMP_FORCE
            jumping = true
            onGround = false
            jumpHeld = true
        }
        if (!jumpDown) {
            jumpHeld = false
            jumping = false
        }
        if (!onGround && !jumpHeld && velY < JUMP_CUTOFF) {
            velY = JUMP_CUTOFF
        }

        if (!onGround) velY += GRAVITY
        velY = min(velY, 16f)

        sonicX += velX
        sonicY += velY

        // Colisão simples e estável
        onGround = false
        val feetY = sonicY + 58f
        val bodyLeft = sonicX + 10f
        val bodyRight = sonicX + 48f
        val bodyTop = sonicY + 8f
        val bodyBottom = sonicY + 56f

        var highestGround = Float.MAX_VALUE

        for (chunk in chunks) {
            val cr = chunk.rect

            // Chão: pés em cima do chunk
            if (bodyRight > cr.left + 8 && bodyLeft < cr.right - 8) {
                if (bodyBottom >= cr.top - 8 && bodyBottom <= cr.top + 28 && velY >= 0) {
                    if (cr.top < highestGround) highestGround = cr.top
                }
            }

            // Parede
            if (bodyBottom > cr.top + 20 && bodyTop < cr.bottom - 10) {
                if (velX > 0 && bodyRight > cr.left && bodyLeft < cr.left + 20) {
                    sonicX = cr.left - 50
                    velX = 0f
                } else if (velX < 0 && bodyLeft < cr.right && bodyRight > cr.right - 20) {
                    sonicX = cr.right + 2
                    velX = 0f
                }
            }
        }

        // Aplica chão
        if (highestGround < Float.MAX_VALUE) {
            sonicY = highestGround - 58f
            velY = 0f
            onGround = true
            jumping = false
        }

        // Limites
        if (sonicX < 5f) {
            sonicX = 5f
            velX = 0f
        }

        if (onGround && abs(velX) < 0.1f && !upDown && !downDown) idleTimer++ else idleTimer = 0

        // Câmera segue nos dois lados
        val targetCam = sonicX - screenW * 0.32f / CAMERA_ZOOM
        camX += (targetCam - camX) * 0.15f
        camX = max(0f, camX)

        timeFrame++
        if (timeFrame >= 60) {
            timeFrame = 0
            timeSec++
        }

        frameTick++
        val spd = abs(velX)
        val delay = when {
            !onGround -> 2
            spd > 5f -> 2
            spd > 1.2f -> 3
            spd > 0.15f -> 5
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
            abs(velX) > 4.8f && animRun.isNotEmpty() -> animRun
            abs(velX) > 0.2f && animWalk.isNotEmpty() -> animWalk
            idleTimer > 130 && animIdleLong.isNotEmpty() -> animIdleLong
            animIdle.isNotEmpty() -> animIdle
            else -> animWalk
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return

        c.drawColor(Color.rgb(56, 112, 208))

        c.save()
        val zx = screenW * 0.35f
        val zy = screenH * 0.5f
        c.translate(zx, zy)
        c.scale(CAMERA_ZOOM, CAMERA_ZOOM)
        c.translate(-zx, -zy)
        c.translate(-camX, 0f)

        paint.color = Color.rgb(28, 140, 28)
        c.drawRect(0f, screenH - 60f, 20000f, screenH, paint)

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

        c.drawText("SCORE", 18f, 48f, hudPaint)
        c.drawText(score.toString().padStart(6), 150f, 48f, hudPaint)
        c.drawText("TIME", 18f, 88f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 150f, 88f, hudPaint)
        c.drawText("RINGS", 18f, 128f, hudPaint)
        c.drawText(rings.toString(), 150f, 128f, hudPaint)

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

        if (e.actionMasked == MotionEvent.ACTION_UP || e.actionMasked == MotionEvent.ACTION_CANCEL) {
            return true
        }

        for (i in 0 until e.pointerCount) {
            val x = e.getX(i)
            val y = e.getY(i)
            if (dpadR.contains(x, y)) {
                val dx = x - dpadR.centerX()
                val dy = y - dpadR.centerY()
                if (abs(dx) > abs(dy) * 0.6f) {
                    if (dx < -10) leftDown = true
                    if (dx > 10) rightDown = true
                } else {
                    if (dy < -10) upDown = true
                    if (dy > 10) downDown = true
                }
            }
            if (jumpR.contains(x, y)) jumpDown = true
        }
        return true
    }
}
