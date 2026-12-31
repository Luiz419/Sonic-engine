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
    private val paint = Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)
    private var screenW = 0f
    private var screenH = 0f

    // Camera (com look-ahead estilo Sonic)
    private var camX = 0f
    private var camLookAhead = 0f

    // Sonic - constantes baseadas no Sonic 1 (escaladas)
    private var sonicX = 300f
    private var sonicY = 500f
    private var velX = 0f
    private var velY = 0f
    private val ACCEL = 0.35f          // aceleração no chão
    private val DECEL = 1.8f           // freio forte ao inverter
    private val FRICTION = 0.28f       // fricção sem input
    private val TOP_SPEED = 9.5f
    private val GRAVITY = 0.55f
    private val JUMP_FORCE = -13.5f
    private val AIR_ACCEL = 0.22f
    private val JUMP_CUTOFF = -6f      // corta o pulo se soltar cedo
    private var facingRight = true
    private var onGround = false
    private var jumping = false
    private var jumpHeld = false

    // Escala do sprite (original ~30px, no vídeo aparece maior)
    private val SPRITE_SCALE = 3.2f

    // HUD
    private var score = 0
    private var rings = 0
    private var timeSec = 0
    private var timeFrame = 0
    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 48f
        typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        setShadowLayer(6f, 3f, 3f, Color.BLACK)
    }

    // Animações
    private val idle = mutableListOf<Bitmap>()
    private val run = mutableListOf<Bitmap>()
    private val jump = mutableListOf<Bitmap>()
    private val spin = mutableListOf<Bitmap>()
    private var frame = 0
    private var frameTick = 0

    // Level chunks
    private val chunks = mutableListOf<Bitmap>()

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
            for (i in 1..40) {
                try {
                    val bmp = BitmapFactory.decodeStream(am.open(String.format("sprites/sonic_%02d.png", i)))
                    val scaled = Bitmap.createScaledBitmap(
                        bmp,
                        (bmp.width * SPRITE_SCALE).toInt(),
                        (bmp.height * SPRITE_SCALE).toInt(),
                        false
                    )
                    when {
                        i <= 4 -> idle.add(scaled)
                        i <= 14 -> run.add(scaled)
                        i <= 22 -> jump.add(scaled)
                        else -> spin.add(scaled)
                    }
                } catch (_: Exception) {}
            }
            for (i in 1..8) {
                try {
                    chunks.add(BitmapFactory.decodeStream(am.open(String.format("chunks/chunk_%02d.png", i))))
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
        val s = 150f
        val m = 24f
        leftR = RectF(m, screenH - s - m, m + s, screenH - m)
        rightR = RectF(m + s + 12, screenH - s - m, m + s * 2 + 12, screenH - m)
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

    private fun update() {
        // Movimento horizontal estilo Sonic
        if (onGround) {
            if (leftDown && !rightDown) {
                if (velX > 0) velX -= DECEL else velX -= ACCEL
                facingRight = false
            } else if (rightDown && !leftDown) {
                if (velX < 0) velX += DECEL else velX += ACCEL
                facingRight = true
            } else {
                // Fricção
                if (abs(velX) < FRICTION) velX = 0f
                else velX -= FRICTION * sign(velX)
            }
            velX = velX.coerceIn(-TOP_SPEED, TOP_SPEED)
        } else {
            // Controle no ar (mais fraco)
            if (leftDown) velX -= AIR_ACCEL
            if (rightDown) velX += AIR_ACCEL
            velX = velX.coerceIn(-TOP_SPEED, TOP_SPEED)
        }

        // Pulo variável
        if (jumpDown && onGround && !jumping) {
            velY = JUMP_FORCE
            jumping = true
            onGround = false
            jumpHeld = true
        }
        if (!jumpDown) jumpHeld = false
        if (jumping && !jumpHeld && velY < JUMP_CUTOFF) {
            velY = JUMP_CUTOFF
        }

        if (!onGround) velY += GRAVITY

        sonicX += velX
        sonicY += velY

        // Chão
        val groundY = screenH - 140f
        val sonicH = (idle.firstOrNull()?.height ?: 96).toFloat()
        if (sonicY + sonicH > groundY) {
            sonicY = groundY - sonicH
            velY = 0f
            onGround = true
            jumping = false
        } else {
            onGround = false
        }

        // Limites
        if (sonicX < 40f) sonicX = 40f

        // Câmera com look-ahead
        val look = if (facingRight) 80f else -80f
        camLookAhead += (look - camLookAhead) * 0.08f
        val target = sonicX - screenW * 0.4f + camLookAhead
        camX += (target - camX) * 0.15f
        camX = max(0f, camX)

        // Tempo
        timeFrame++
        if (timeFrame >= 60) {
            timeFrame = 0
            timeSec++
        }

        // Animação baseada na velocidade
        frameTick++
        val speed = abs(velX)
        val delay = when {
            !onGround -> 4
            speed > 7f -> 2
            speed > 3f -> 3
            speed > 0.5f -> 5
            else -> 8
        }
        if (frameTick >= delay) {
            frameTick = 0
            val list = when {
                !onGround -> if (spin.isNotEmpty()) spin else jump
                speed > 0.4f -> run
                else -> idle
            }
            if (list.isNotEmpty()) frame = (frame + 1) % list.size
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return

        // Céu
        c.drawColor(Color.rgb(56, 112, 208))

        c.save()
        c.translate(-camX, 0f)

        // Chunks como fundo/meio
        chunks.forEachIndexed { i, bmp ->
            val x = i * 700f
            val y = screenH - bmp.height.toFloat() - 60f
            c.drawBitmap(bmp, x, y, paint)
        }

        // Chão longo
        paint.color = Color.rgb(40, 160, 40)
        c.drawRect(0f, screenH - 100f, camX + screenW + 2000f, screenH, paint)

        // Sonic
        val list = when {
            !onGround -> if (spin.isNotEmpty()) spin else jump
            abs(velX) > 0.4f -> run
            else -> idle
        }
        if (list.isNotEmpty()) {
            var bmp = list[frame % list.size]
            if (!facingRight) {
                val m = Matrix().apply { preScale(-1f, 1f) }
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            c.drawBitmap(bmp, sonicX, sonicY, paint)
        }

        c.restore()

        // HUD fixo (igual ao vídeo)
        c.drawText("SCORE", 36f, 70f, hudPaint)
        c.drawText(score.toString().padStart(6), 200f, 70f, hudPaint)
        c.drawText("TIME", 36f, 125f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 200f, 125f, hudPaint)
        c.drawText("RINGS", 36f, 180f, hudPaint)
        c.drawText(rings.toString(), 200f, 180f, hudPaint)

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
