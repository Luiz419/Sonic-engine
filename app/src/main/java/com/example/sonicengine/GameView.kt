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
    private val paint = Paint()
    private var screenX = 0
    private var screenY = 0

    // Sonic physics
    private var sonicX = 100f
    private var sonicY = 300f
    private var velocityX = 0f
    private var velocityY = 0f
    private val gravity = 0.8f
    private val jumpForce = -18f
    private val moveSpeed = 8f
    private var isJumping = false
    private var facingRight = true
    private var onGround = false

    // Animations
    private val idleFrames = mutableListOf<Bitmap>()
    private val runFrames = mutableListOf<Bitmap>()
    private val jumpFrames = mutableListOf<Bitmap>()
    private var currentFrame = 0
    private var frameTimer = 0
    private val frameDelay = 5
    private var currentAnimation = "idle"

    // Level chunks
    private val levelChunks = mutableListOf<Bitmap>()

    // Virtual controls
    private val controlButtons = mutableMapOf<String, Bitmap>()
    private var leftPressed = false
    private var rightPressed = false
    private var jumpPressed = false

    // Button positions (updated in surfaceCreated)
    private var leftBtnRect = RectF()
    private var rightBtnRect = RectF()
    private var jumpBtnRect = RectF()
    private var actionBtnRect = RectF()

    init {
        holder.addCallback(this)
        isFocusable = true
        loadSprites()
        loadControls()
    }

    private fun loadSprites() {
        try {
            val assetManager = context.assets
            for (i in 1..20) {
                val name = String.format("sprites/sonic_%02d.png", i)
                val stream = assetManager.open(name)
                val bmp = BitmapFactory.decodeStream(stream)
                when {
                    i <= 4 -> idleFrames.add(bmp)
                    i <= 12 -> runFrames.add(bmp)
                    else -> jumpFrames.add(bmp)
                }
                stream.close()
            }
            for (i in 1..5) {
                val name = String.format("chunks/chunk_%02d.png", i)
                val stream = assetManager.open(name)
                levelChunks.add(BitmapFactory.decodeStream(stream))
                stream.close()
            }
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    private fun loadControls() {
        try {
            val assetManager = context.assets
            // Load main control images (adjust mapping as needed)
            controlButtons["dpad"] = BitmapFactory.decodeStream(assetManager.open("controles/botao_01.png"))
            controlButtons["left"] = BitmapFactory.decodeStream(assetManager.open("controles/botao_02.png"))
            controlButtons["right"] = BitmapFactory.decodeStream(assetManager.open("controles/botao_03.png"))
            controlButtons["jump"] = BitmapFactory.decodeStream(assetManager.open("controles/botao_11.png"))
            controlButtons["action"] = BitmapFactory.decodeStream(assetManager.open("controles/botao_06.png"))
        } catch (e: IOException) {
            e.printStackTrace()
        }
    }

    override fun surfaceCreated(holder: SurfaceHolder) {
        screenX = width
        screenY = height
        setupControlPositions()
        isPlaying = true
        thread = Thread(this)
        thread?.start()
    }

    private fun setupControlPositions() {
        val size = 120f
        val margin = 40f
        // Left side D-pad area
        leftBtnRect = RectF(margin, screenY - size - margin, margin + size, screenY - margin)
        rightBtnRect = RectF(margin + size + 20, screenY - size - margin, margin + size * 2 + 20, screenY - margin)
        // Right side action buttons
        jumpBtnRect = RectF(screenX - size - margin, screenY - size - margin, screenX - margin, screenY - margin)
        actionBtnRect = RectF(screenX - size * 2 - margin - 20, screenY - size - margin, screenX - size - margin - 20, screenY - margin)
    }

    override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

    override fun surfaceDestroyed(holder: SurfaceHolder) {
        isPlaying = false
        try {
            thread?.join()
        } catch (e: InterruptedException) {
            e.printStackTrace()
        }
    }

    override fun run() {
        while (isPlaying) {
            update()
            draw()
            control()
        }
    }

    private fun update() {
        // Movement based on virtual buttons
        velocityX = 0f
        if (leftPressed) {
            velocityX = -moveSpeed
            facingRight = false
        }
        if (rightPressed) {
            velocityX = moveSpeed
            facingRight = true
        }

        if (jumpPressed && onGround) {
            velocityY = jumpForce
            isJumping = true
            onGround = false
        }

        if (!onGround) {
            velocityY += gravity
        }

        sonicX += velocityX
        sonicY += velocityY

        val groundY = screenY - 80f
        if (sonicY + 40 > groundY) {
            sonicY = groundY - 40
            velocityY = 0f
            onGround = true
            isJumping = false
        } else {
            onGround = false
        }

        if (sonicX < 0) sonicX = 0f
        if (sonicX > screenX - 40) sonicX = screenX - 40f

        frameTimer++
        if (frameTimer >= frameDelay) {
            frameTimer = 0
            val frames = when (currentAnimation) {
                "run" -> runFrames
                "jump" -> jumpFrames
                else -> idleFrames
            }
            if (frames.isNotEmpty()) {
                currentFrame = (currentFrame + 1) % frames.size
            }
        }

        currentAnimation = when {
            isJumping -> "jump"
            velocityX != 0f -> "run"
            else -> "idle"
        }
    }

    private fun draw() {
        if (holder.surface.isValid) {
            val canvas = holder.lockCanvas()
            canvas.drawColor(Color.CYAN)

            if (levelChunks.isNotEmpty()) {
                val chunk = levelChunks[0]
                canvas.drawBitmap(chunk, 0f, screenY - chunk.height.toFloat(), paint)
            }

            // Draw Sonic
            val frames = when (currentAnimation) {
                "run" -> runFrames
                "jump" -> jumpFrames
                else -> idleFrames
            }
            if (frames.isNotEmpty()) {
                var bmp = frames[currentFrame % frames.size]
                if (!facingRight) {
                    val matrix = Matrix()
                    matrix.preScale(-1f, 1f)
                    bmp = Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, matrix, true)
                }
                canvas.drawBitmap(bmp, sonicX, sonicY, paint)
            }

            // Ground
            paint.color = Color.GREEN
            canvas.drawRect(0f, screenY - 40f, screenX.toFloat(), screenY.toFloat(), paint)

            // Draw virtual controls
            drawControls(canvas)

            holder.unlockCanvasAndPost(canvas)
        }
    }

    private fun drawControls(canvas: Canvas) {
        controlButtons["dpad"]?.let { canvas.drawBitmap(it, null, leftBtnRect, paint) }
        if (leftPressed) controlButtons["left"]?.let { canvas.drawBitmap(it, null, leftBtnRect, paint) }
        if (rightPressed) controlButtons["right"]?.let { canvas.drawBitmap(it, null, rightBtnRect, paint) }
        controlButtons["jump"]?.let { canvas.drawBitmap(it, null, jumpBtnRect, paint) }
        controlButtons["action"]?.let { canvas.drawBitmap(it, null, actionBtnRect, paint) }
    }

    private fun control() {
        try {
            Thread.sleep(17)
        } catch (e: InterruptedException) {
            e.printStackTrace()
        }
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
            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_CANCEL -> {
                leftPressed = false
                rightPressed = false
                jumpPressed = false
            }
        }
        return true
    }
}
