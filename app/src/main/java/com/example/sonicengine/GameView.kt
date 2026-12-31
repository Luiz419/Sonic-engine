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

    private var sonicX = 180f
    private var sonicY = 0f
    private var velX = 0f
    private var velY = 0f

    // Física mais pesada e controlável (escalada do Sonic 1)
    private val ACCEL = 0.55f
    private val DECEL = 2.8f
    private val FRICTION = 0.48f
    private val TOP_SPEED = 7.8f
    private val GRAVITY = 1.15f
    private val JUMP_FORCE = -15.5f
    private val AIR_ACCEL = 0.12f
    private val JUMP_CUTOFF = -4.5f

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

        // Layout alinhado - chunks lado a lado com base correta
        val chunkScale = 1.5f
        val groundTop = 420f   // topo do chão principal
        val chunkW = 256f * chunkScale
        val chunkH = 256f * chunkScale

        // Posições X sequenciais + variação de altura (offset negativo = mais alto)
        val heights = listOf(
            0f, 0f, 0f, -20f, -40f, -60f, -40f, -20f, 0f, 0f,
            -30f, -70f, -100f, -70f, -30f, 0f, 0f,
            -20f, -50f, -80f, -50f, -20f, 0f,
            -40f, -90f, -120f, -90f, -40f, 0f, 0f,
            -15f, -35f, -55f, -35f, -15f, 0f,
            -25f, -60f, -90f, -60f, -25f, 0f, 0f, 0f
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
                val x = i * (chunkW - 2f)   // quase colados, leve sobreposição
                val y = groundTop - hOff - sc.height
                chunks.add(Chunk(sc, x, y))
            } catch (_: Exception) {}
        }

        // Sonic nasce em cima do primeiro chunk
        if (chunks.isNotEmpty()) {
            sonicY = chunks[0].y - 80f
            sonicX = chunks[0].x + 80f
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

    private fun getSonicRect(): RectF {
        val w = (animIdle.firstOrNull()?.width ?: 56).toFloat()
        val h = (animIdle.firstOrNull()?.height ?: 56).toFloat()
        return RectF(sonicX + 6, sonicY + 4, sonicX + w - 6, sonicY + h - 2)
    }

    private fun update() {
        // Movimento — só acelera se o botão estiver pressionado
        if (onGround) {
            if (leftDown && !rightDown) {
                if (velX > 0.3f) velX -= DECEL else velX -= ACCEL
                facingRight = false
            } else if (rightDown && !leftDown) {
                if (velX < -0.3f) velX += DECEL else velX += ACCEL
                facingRight = true
            } else {
                // Fricção forte quando solta
                if (abs(velX) < FRICTION * 1.2f) velX = 0f
                else velX -= FRICTION * sign(velX)
            }
            velX = velX.coerceIn(-TOP_SPEED, TOP_SPEED)
        } else {
            if (leftDown) velX -= AIR_ACCEL
            if (rightDown) velX += AIR_ACCEL
            velX = velX.coerceIn(-TOP_SPEED * 0.95f, TOP_SPEED * 0.95f)
        }

        // Pulo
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
        velY = min(velY, 18f)

        sonicX += velX
        sonicY += velY

        // Colisão + rampas
        onGround = false
        var groundY = Float.MAX_VALUE
        var slopeDir = 0f   // -1 descendo pra esquerda, +1 descendo pra direita

        val sonic = getSonicRect()
        val feetX = sonic.centerX()

        for (chunk in chunks) {
            val cr = chunk.rect
            // Verifica se os pés estão acima deste chunk
            if (feetX >= cr.left - 10 && feetX <= cr.right + 10) {
                val top = cr.top
                if (top < groundY && top <= sonic.bottom + 20 && top >= sonic.bottom - 40) {
                    groundY = top
                }
            }
            // Colisão lateral
            if (RectF.intersects(sonic, cr)) {
                if (velX > 0 && sonic.right - velX <= cr.left + 6 && sonic.centerY() > cr.top + 20) {
                    sonicX = cr.left - sonic.width() - 4
                    velX = 0f
                } else if (velX < 0 && sonic.left - velX >= cr.right - 6 && sonic.centerY() > cr.top + 20) {
                    sonicX = cr.right + 4
                    velX = 0f
                }
            }
        }

        // Aplica chão e rampa
        if (groundY < Float.MAX_VALUE && velY >= -2f) {
            val targetY = groundY - (sonic.height() - 4)
            if (sonicY >= targetY - 25) {
                sonicY = targetY
                velY = 0f
                onGround = true
                jumping = false

                // Detecta inclinação simples (altura dos vizinhos)
                var leftH = groundY
                var rightH = groundY
                for (c in chunks) {
                    if (c.x + c.bmp.width * 0.3f < feetX && c.x + c.bmp.width > feetX - 80) {
                        leftH = min(leftH, c.y)
                    }
                    if (c.x < feetX + 80 && c.x + c.bmp.width * 0.7f > feetX) {
                        rightH = min(rightH, c.y)
                    }
                }
                val diff = rightH - leftH
                if (abs(diff) > 8f) {
                    slopeDir = sign(diff)   // positivo = sobe pra direita
                    // Força da rampa
                    val slopeForce = (abs(diff) / 60f).coerceIn(0.15f, 0.8f)
                    if (slopeDir > 0) velX -= slopeForce * 0.6f   // sobe perde velocidade
                    else velX += slopeForce * 0.9f                 // desce ganha velocidade
                }
            }
        }

        // Chão base
        val baseGround = screenH - 90f
        if (sonicY + (animIdle.firstOrNull()?.height ?: 56) > baseGround) {
            sonicY = baseGround - (animIdle.firstOrNull()?.height ?: 56).toFloat()
            velY = 0f
            onGround = true
            jumping = false
        }

        if (sonicX < 10f) sonicX = 10f

        if (onGround && abs(velX) < 0.15f && !upDown && !downDown) idleTimer++ else idleTimer = 0

        val target = sonicX - (screenW * 0.38f) / CAMERA_ZOOM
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
            !onGround -> 2
            speed > 5f -> 2
            speed > 1.2f -> 3
            speed > 0.15f -> 5
            else -> 9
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
            abs(velX) > 5.2f && animRun.isNotEmpty() -> animRun
            abs(velX) > 0.25f && animWalk.isNotEmpty() -> animWalk
            idleTimer > 150 && animIdleLong.isNotEmpty() -> animIdleLong
            animIdle.isNotEmpty() -> animIdle
            else -> animWalk
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val c = holder.lockCanvas() ?: return

        c.drawColor(Color.rgb(56, 112, 208))

        c.save()
        // Câmera mais próxima (zoom)
        val zoomCenterX = screenW * 0.38f
        val zoomCenterY = screenH * 0.55f
        c.translate(zoomCenterX, zoomCenterY)
        c.scale(CAMERA_ZOOM, CAMERA_ZOOM)
        c.translate(-zoomCenterX, -zoomCenterY)
        c.translate(-camX, 0f)

        paint.color = Color.rgb(28, 140, 28)
        c.drawRect(0f, screenH - 75f, 20000f, screenH, paint)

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

        // HUD
        c.drawText("SCORE", 20f, 50f, hudPaint)
        c.drawText(score.toString().padStart(6), 155f, 50f, hudPaint)
        c.drawText("TIME", 20f, 92f, hudPaint)
        c.drawText(String.format("%d'%02d", timeSec / 60, timeSec % 60), 155f, 92f, hudPaint)
        c.drawText("RINGS", 20f, 134f, hudPaint)
        c.drawText(rings.toString(), 155f, 134f, hudPaint)

        // Controles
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
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            return true
        }

        for (i in 0 until e.pointerCount) {
            val x = e.getX(i)
            val y = e.getY(i)
            if (dpadR.contains(x, y)) {
                val cx = dpadR.centerX()
                val cy = dpadR.centerY()
                val dx = x - cx
                val dy = y - cy
                if (abs(dx) > abs(dy) * 0.7f) {
                    if (dx < -15) leftDown = true
                    if (dx > 15) rightDown = true
                } else {
                    if (dy < -15) upDown = true
                    if (dy > 15) downDown = true
                }
            }
            if (jumpR.contains(x, y)) jumpDown = true
        }
        return true
    }
}
