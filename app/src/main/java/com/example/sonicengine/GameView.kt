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

    // Sonic - tamanho menor + física mais pesada
    private var sonicX = 200f
    private var sonicY = 400f
    private var velX = 0f
    private var velY = 0f
    private val ACCEL = 0.45f
    private val DECEL = 2.2f
    private val FRICTION = 0.35f
    private val TOP_SPEED = 8.5f
    private val GRAVITY = 0.95f          // bem mais forte (não flutua)
    private val JUMP_FORCE = -14.5f
    private val AIR_ACCEL = 0.18f
    private val JUMP_CUTOFF = -5f
    private var facingRight = true
    private var onGround = false
    private var jumping = false
    private var jumpHeld = false

    // Escala menor (como antes)
    private val SPRITE_SCALE = 1.85f

    // HUD
    private var score = 0
    private var rings = 0
    private var timeSec = 0
    private var timeFrame = 0
    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 42f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(4f, 2f, 2f, Color.BLACK)
    }

    // Animações
    private val idle = mutableListOf<Bitmap>()
    private val run = mutableListOf<Bitmap>()
    private val jumpAnim = mutableListOf<Bitmap>()
    private val spinAnim = mutableListOf<Bitmap>()
    private var frame = 0
    private var frameTick = 0

    // Chunks com colisão
    private data class Chunk(val bmp: Bitmap, val x: Float, val y: Float) {
        val rect: RectF get() = RectF(x, y, x + bmp.width, y + bmp.height)
    }
    private val chunks = mutableListOf<Chunk>()

    // Controles
    private val buttons = mutableMapOf<String, Bitmap>()
    private var leftDown = false
    private var rightDown = false
    private var jumpDown = false
    private var leftR = RectF()
    private var rightR = RectF()
    private var jumpR = RectF()

    init {
        holder.addCallback(this)
        isFocusable = true
        loadAssets()
    }

    private fun loadAssets() {
        try {
            val am = context.assets
            for (i in 1..60) {
                try {
                    val raw = BitmapFactory.decodeStream(am.open(String.format("sprites/sonic_%02d.png", i)))
                    val bmp = Bitmap.createScaledBitmap(
                        raw,
                        (raw.width * SPRITE_SCALE).toInt(),
                        (raw.height * SPRITE_SCALE).toInt(),
                        false
                    )
                    when {
                        i <= 5 -> idle.add(bmp)
                        i <= 18 -> run.add(bmp)
                        i <= 28 -> jumpAnim.add(bmp)
                        else -> spinAnim.add(bmp)
                    }
                } catch (_: Exception) {}
            }

            // Posiciona chunks com colisão (nível simples estilo Green Hill)
            val positions = listOf(
                0f to 0f, 800f to -40f, 1400f to 20f, 2100f to -80f,
                2800f to 10f, 3400f to -30f, 4200f to 0f, 5000f to -50f
            )
            positions.forEachIndexed { idx, (px, pyOff) ->
                try {
                    val bmp = BitmapFactory.decodeStream(am.open(String.format("chunks/chunk_%02d.png", (idx % 20) + 1)))
                    val scaled = Bitmap.createScaledBitmap(bmp, (bmp.width * 1.1f).toInt(), (bmp.height * 1.1f).toInt(), false)
                    val ground = 620f
                    chunks.add(Chunk(scaled, px, ground - scaled.height + pyOff))
                } catch (_: Exception) {}
            }

            try {
                buttons["left"] = BitmapFactory.decodeStream(am.open("controles/botao_02.png"))
                buttons["right"] = BitmapFactory.decodeStream(am.open("controles/botao_03.png"))
                buttons["jump"] = BitmapFactory.decodeStream(am.open("controles/botao_11.png"))
            } catch (_: Exception) {}
        } catch (e: Exception) { e.printStackTrace() }
    }

    override fun surfaceCreated(h: SurfaceHolder) {
        screenW = width.toFloat()
        screenH = height.toFloat()
        val s = 140f
        val m = 20f
        leftR = RectF(m, screenH - s - m, m + s, screenH - m)
        rightR = RectF(m + s + 10, screenH - s - m, m + s * 2 + 10, screenH - m)
        jumpR = RectF(screenW - s - m, screenH - s - m, screenW - m, screenH - m)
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
        val w = (idle.firstOrNull()?.width ?: 48).toFloat()
        val h = (idle.firstOrNull()?.height ?: 48).toFloat()
        return RectF(sonicX, sonicY, sonicX + w, sonicY + h)
    }

    private fun update() {
        // Horizontal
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

        // Pulo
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

        // Colisão com chunks
        onGround = false
        val sonic = getSonicRect()
        for (chunk in chunks) {
            val cr = chunk.rect
            if (RectF.intersects(sonic, cr)) {
                // Em cima da chunk
                if (velY >= 0 && sonic.bottom - velY <= cr.top + 20) {
                    sonicY = cr.top - sonic.height()
                    velY = 0f
                    onGround = true
                    jumping = false
                }
                // Lados
                else if (velX > 0 && sonic.right - velX <= cr.left + 8) {
                    sonicX = cr.left - sonic.width()
                    velX = 0f
                } else if (velX < 0 && sonic.left - velX >= cr.right - 8) {
                    sonicX = cr.right
                    velX = 0f
                }
            }
        }

        // Chão base
        val baseGround = screenH - 110f
        if (sonicY + sonic.height() > baseGround) {
            sonicY = baseGround - sonic.height()
            velY = 0f
            onGround = true
            jumping = false
        }

        if (sonicX < 30f) sonicX = 30f

        // Câmera mais próxima
        val target = sonicX - screenW * 0.35f
        camX += (target - camX) * 0.18f
        camX = max(0f, camX)

        timeFrame++
        if (timeFrame >= 60) {
            timeFrame = 0
            timeSec++
        }

        // Animação
        frameTick++
        val speed = abs(velX)
        val delay = when {
            !onGround -> 3
            speed > 6f -> 2
            speed > 2f -> 3
            speed > 0.3f -> 5
            else -> 10
        }
        if (frameTick >= delay) {
            frameTick = 0
            val list = currentAnim()
            if (list.isNotEmpty()) frame = (frame + 1) % list.size
        }
    }

    private fun currentAnim(): List<Bitmap> {
        return when {
            !onGround && spinAnim.isNotEmpty() -> spinAnim
            !onGround && jumpAnim.isNotEmpty() -> jumpAnim
            abs(velX) > 0.3f && run.isNotEmpty() -> run
            else -> idle
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return

        c.drawColor(Color.rgb(56, 112, 208))

        c.save()
        c.translate(-camX, 0f)

        // Chão
        paint.color = Color.rgb(32, 150, 32)
        c.drawRect(0f, screenH - 90f, camX + screenW + 3000f, screenH, paint)

        // Chunks
        for (chunk in chunks) {
            c.drawBitmap(chunk.bmp, chunk.x, chunk.y, paint)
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
        c.drawText("SCORE", 28f, 60f, hudPaint)
        c.drawText(score.toString().padStart(6), 180f, 60f, hudPaint)
        c.drawText("TIME", 28f, 110f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 180f, 110f, hudPaint)
        c.drawText("RINGS", 28f, 160f, hudPaint)
        c.drawText(rings.toString(), 180f, 160f, hudPaint)

        // Controles
        buttons["left"]?.let { c.drawBitmap(it, null, leftR, paint) }
        buttons["right"]?.let { c.drawBitmap(it, null, rightR, paint) }
        buttons["jump"]?.let { c.drawBitmap(it, null, jumpR, paint) }

        holder.unlockCanvasAndPost(c)
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val x = e.x
        val y = e.y
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN -> {
                leftDown = leftR.contains(x, y)
                rightDown = rightR.contains(x, y)
                jumpDown = jumpR.contains(x, y)
            }
            else -> {
                leftDown = false
                rightDown = false
                jumpDown = false
            }
        }
        return true
    }
}
