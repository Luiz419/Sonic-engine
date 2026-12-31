package com.example.sonicengine

import android.content.Context
import android.graphics.*
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import java.io.IOException

class GameView(context: Context) : SurfaceView(context), SurfaceHolder.Callback, Runnable {
    private var thread: Thread? = null
    private var isPlaying = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var screenX = 0
    private var screenY = 0

    // Camera
    private var cameraX = 0f
    private var cameraY = 0f

    // Sonic physics (estilo clássico com aceleração)
    private var sonicX = 200f
    private var sonicY = 400f
    private var velocityX = 0f
    private var velocityY = 0f
    private val maxSpeed = 12f
    private val acceleration = 0.6f
    private val deceleration = 0.8f
    private val gravity = 0.75f
    private val jumpForce = -16f
    private var isJumping = false
    private var facingRight = true
    private var onGround = false

    // HUD
    private var score = 0
    private var rings = 0
    private var timeSeconds = 0
    private var timeFrames = 0
    private val hudPaint = Paint().apply {
        color = Color.WHITE
        textSize = 42f
        typeface = Typeface.MONOSPACE
        setShadowLayer(4f, 2f, 2f, Color.BLACK)
    }

    // Animations
    private val idleFrames = mutableListOf<Bitmap>()
    private val runFrames = mutableListOf<Bitmap>()
    private val jumpFrames = mutableListOf<Bitmap>()
    private val spinFrames = mutableListOf<Bitmap>()
    private var currentFrame = 0
    private var frameTimer = 0
    private var currentAnimation = "idle"

    // Level
    private val levelChunks = mutableListOf<Bitmap>()

    // Controls
    private val controlButtons = mutableMapOf<String, Bitmap>()
    private var leftPressed = false
    private var rightPressed = false
    private var jumpPressed = false
    private var leftBtnRect = RectF()
    private var rightBtnRect = RectF()
    private var jumpBtnRect = RectF()

    init {
        holder.addCallback(this)
        isFocusable = true
        loadSprites()
        loadControls()
    }

    private fun loadSprites() {
        try {
            val am = context.assets
            for (i in 1..30) {
                val name = String.format("sprites/sonic_%02d.png", i)
                val bmp = BitmapFactory.decodeStream(am.open(name))
                when {
                    i <= 3 -> idleFrames.add(bmp)
                    i <= 10 -> runFrames.add(bmp)
                    i <= 16 -> jumpFrames.add(bmp)
                    else -> spinFrames.add(bmp)
                }
            }
            for (i in 1..3) {
                val name = String.format("chunks/chunk_%02d.png", i)
                levelChunks.add(BitmapFactory.decodeStream(am.open(name)))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun loadControls() {
        try {
            val am = context.assets
            controlButtons["left"] = BitmapFactory.decodeStream(am.open("controles/botao_02.png"))
            controlButtons["right"] = BitmapFactory.decodeStream(am.open("controles/botao_03.png"))
            controlButtons["jump"] = BitmapFactory.decodeStream(am.open("controles/botao_11.png"))
        } catch (e: Exception) { e.printStackTrace() }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenX = width
        screenY = height
        setupControls()
        isPlaying = true
        thread = Thread(this)
        thread?.start()
    }

    private fun setupControls() {
        val s = 140f
        val m = 30f
        leftBtnRect = RectF(m, screenY - s - m, m + s, screenY - m)
        rightBtnRect = RectF(m + s + 15, screenY - s - m, m + s * 2 + 15, screenY - m)
        jumpBtnRect = RectF(screenX - s - m, screenY - s - m, screenX - m, screenY - m)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}
    override fun surfaceDestroyed(holder: SurfaceHolder) {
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
        // Física com aceleração (estilo Sonic)
        if (leftPressed) {
            velocityX -= acceleration
            facingRight = false
        } else if (rightPressed) {
            velocityX += acceleration
            facingRight = true
        } else {
            // Desaceleração
            if (velocityX > 0) velocityX = maxOf(0f, velocityX - deceleration)
            if (velocityX < 0) velocityX = minOf(0f, velocityX + deceleration)
        }

        velocityX = velocityX.coerceIn(-maxSpeed, maxSpeed)

        if (jumpPressed && onGround) {
            velocityY = jumpForce
            isJumping = true
            onGround = false
            rings += 1 // só pra demonstrar
        }

        if (!onGround) velocityY += gravity

        sonicX += velocityX
        sonicY += velocityY

        // Chão simples
        val ground = screenY - 120f
        if (sonicY + 48 > ground) {
            sonicY = ground - 48
            velocityY = 0f
            onGround = true
            isJumping = false
        } else onGround = false

        // Câmera (segue o Sonic com suavização)
        val targetCamX = sonicX - screenX / 2f + 40
        cameraX += (targetCamX - cameraX) * 0.12f
        cameraX = maxOf(0f, cameraX)

        // Tempo
        timeFrames++
        if (timeFrames >= 60) {
            timeFrames = 0
            timeSeconds++
        }

        // Animação
        frameTimer++
        val animSpeed = if (kotlin.math.abs(velocityX) > 6) 3 else 5
        if (frameTimer >= animSpeed) {
            frameTimer = 0
            val list = when {
                isJumping || !onGround -> if (spinFrames.isNotEmpty()) spinFrames else jumpFrames
                kotlin.math.abs(velocityX) > 1 -> runFrames
                else -> idleFrames
            }
            if (list.isNotEmpty()) currentFrame = (currentFrame + 1) % list.size
        }

        currentAnimation = when {
            !onGround -> "spin"
            kotlin.math.abs(velocityX) > 1 -> "run"
            else -> "idle"
        }
    }

    private fun draw() {
        if (!holder.surface.isValid) return
        val canvas = holder.lockCanvas() ?: return

        canvas.drawColor(Color.rgb(40, 80, 160)) // céu

        canvas.save()
        canvas.translate(-cameraX, 0f)

        // Fundo com chunks
        levelChunks.forEachIndexed { i, bmp ->
            canvas.drawBitmap(bmp, i * 800f, screenY - bmp.height.toFloat() - 40, paint)
        }

        // Sonic
        val frames = when (currentAnimation) {
            "run" -> runFrames
            "spin" -> if (spinFrames.isNotEmpty()) spinFrames else jumpFrames
            else -> idleFrames
        }
        if (frames.isNotEmpty()) {
            var bmp = frames[currentFrame % frames.size]
            if (!facingRight) {
                val m = Matrix()
                m.preScale(-1f, 1f)
                bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
            }
            canvas.drawBitmap(bmp, sonicX, sonicY, paint)
        }

        // Chão
        paint.color = Color.rgb(34, 139, 34)
        canvas.drawRect(0f, screenY - 80f, 3000f, screenY.toFloat(), paint)

        canvas.restore()

        // HUD (fixo na tela, igual ao vídeo)
        canvas.drawText("SCORE", 40f, 60f, hudPaint)
        canvas.drawText(score.toString().padStart(6, ' '), 180f, 60f, hudPaint)
        canvas.drawText("TIME", 40f, 110f, hudPaint)
        canvas.drawText(String.format("%d'%02d", timeSeconds / 60, timeSeconds % 60), 180f, 110f, hudPaint)
        canvas.drawText("RINGS", 40f, 160f, hudPaint)
        canvas.drawText(rings.toString(), 180f, 160f, hudPaint)

        // Controles virtuais
        controlButtons["left"]?.let { canvas.drawBitmap(it, null, leftBtnRect, paint) }
        controlButtons["right"]?.let { canvas.drawBitmap(it, null, rightBtnRect, paint) }
        controlButtons["jump"]?.let { canvas.drawBitmap(it, null, jumpBtnRect, paint) }

        holder.unlockCanvasAndPost(canvas)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val x = event.x
        val y = event.y
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_MOVE, MotionEvent.ACTION_POINTER_DOWN -> {
                leftPressed = leftBtnRect.contains(x, y)
                rightPressed = rightBtnRect.contains(x, y)
                jumpPressed = jumpBtnRect.contains(x, y)
            }
            else -> {
                leftPressed = false
                rightPressed = false
                jumpPressed = false
            }
        }
        return true
    }
}
