package chessgm.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import kotlin.math.abs

class MainActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val layout = LinearLayout(this)
        layout.orientation = LinearLayout.VERTICAL
        layout.gravity = Gravity.CENTER
        layout.setPadding(48, 48, 48, 48)
        layout.setBackgroundColor(0xFF070A12.toInt())

        val title = TextView(this)
        title.text = "CHESS GM 3000 // OFFLINE BOT MODE"
        title.textSize = 18f
        title.setTextColor(0xFF00FF88.toInt())
        title.setPadding(0, 0, 0, 24)

        val btnAcc = Button(this)
        btnAcc.text = "1. Включить управление ходами"
        btnAcc.setOnClickListener {
            Toast.makeText(this, "Найди 'Chess GM 3000' и включи!", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        val btnOverlay = Button(this)
        btnOverlay.text = "2. Разрешить сетку поверх шахмат"
        btnOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + packageName)))
            } else {
                Toast.makeText(this, "Уже разрешено!", Toast.LENGTH_SHORT).show()
            }
        }

        val btnScreen = Button(this)
        btnScreen.text = "3. Запустить зрение и гроссмейстера"
        btnScreen.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Сначала нажми кнопку 2!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (ChessAccessibilityService.instance == null) {
                Toast.makeText(this, "Сначала включи службу в кнопке 1!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            @Suppress("DEPRECATION")
            startActivityForResult(mpm.createScreenCaptureIntent(), 909)
        }

        layout.addView(title)
        layout.addView(btnAcc)
        layout.addView(btnOverlay)
        layout.addView(btnScreen)
        setContentView(layout)
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 909 && resultCode == Activity.RESULT_OK && data != null) {
            val intent = Intent(this, ChessVisionService::class.java)
            intent.putExtra("code", resultCode)
            intent.putExtra("data", data)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent)
            else startService(intent)

            ChessAccessibilityService.instance?.showChessHUD()
            moveTaskToBack(true)
        }
    }
}
class ChessVisionService : Service() {
    companion object {
        var latestFrame: Bitmap? = null
    }

    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var reader: ImageReader? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel("chess_gm", "Chess GM Vision", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(ch)
            val notif = Notification.Builder(this, "chess_gm")
                .setContentTitle("Chess GM 3000 активен")
                .setSmallIcon(android.R.drawable.ic_menu_view)
                .build()
            startForeground(202, notif)
        }

        val code = intent?.getIntExtra("code", Activity.RESULT_CANCELED) ?: return START_NOT_STICKY
        @Suppress("DEPRECATION")
        val data: Intent? = intent.getParcelableExtra("data")
        if (data != null) {
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projection = mpm.getMediaProjection(code, data)
            val dm = resources.displayMetrics
            reader = ImageReader.newInstance(dm.widthPixels, dm.heightPixels, PixelFormat.RGBA_8888, 2)
            virtualDisplay = projection?.createVirtualDisplay(
                "ChessCap", dm.widthPixels, dm.heightPixels, dm.densityDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader?.surface, null, null
            )
            reader?.setOnImageAvailableListener({ r ->
                val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
                val planes = img.planes
                val buf = planes[0].buffer
                val pixelStride = planes[0].pixelStride
                val rowStride = planes[0].rowStride
                val rowPadding = rowStride - pixelStride * dm.widthPixels
                val bmp = Bitmap.createBitmap(dm.widthPixels + rowPadding / pixelStride, dm.heightPixels, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(buf)
                img.close()
                val cropped = Bitmap.createBitmap(bmp, 0, 0, dm.widthPixels, dm.heightPixels)
                bmp.recycle()
                latestFrame?.recycle()
                latestFrame = cropped
            }, Handler(Looper.getMainLooper()))
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        super.onDestroy()
        virtualDisplay?.release()
        reader?.close()
        projection?.stop()
    }
} class ChessAccessibilityService : AccessibilityService() {
    companion object {
        var instance: ChessAccessibilityService? = null
    }

    private var wm: WindowManager? = null
    private var panelView: LinearLayout? = null
    private var boardOverlay: View? = null
    private val handler = Handler(Looper.getMainLooper())

    private var boardX = 60
    private var boardY = 420
    private var boardSize = 960
    private var boardLocked = false
    private var playAsWhite = true
    private var isThinking = false

    private var board = Array(8) { CharArray(8) { '.' } }
    private var prevCellLums = Array(8) { FloatArray(8) }
    private var arrowFrom: Pair<Int, Int>? = null
    private var arrowTo: Pair<Int, Int>? = null

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        resetStartingBoard()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    override fun onDestroy() {
        super.onDestroy()
        instance = null
        panelView?.let { try { wm?.removeView(it) } catch (e: Exception) {} }
        boardOverlay?.let { try { wm?.removeView(it) } catch (e: Exception) {} }
    }

    private fun resetStartingBoard() {
        val init = if (playAsWhite) {
            arrayOf(
                "rnbqkbnr",
                "pppppppp",
                "........",
                "........",
                "........",
                "........",
                "PPPPPPPP",
                "RNBQKBNR"
            )
        } else {
            arrayOf(
                "RNBKQBNR",
                "PPPPPPPP",
                "........",
                "........",
                "........",
                "........",
                "pppppppp",
                "rnbkqbnr"
            )
        }
        for (r in 0..7) {
            for (c in 0..7) {
                board[r][c] = init[r][c]
            }
        }
        arrowFrom = null
        arrowTo = null
        boardOverlay?.invalidate()
    }

    fun showChessHUD() {
        if (panelView != null) return
        val wManager = wm ?: return
        val dm = resources.displayMetrics
        boardSize = (dm.widthPixels * 0.92).toInt()
        boardX = ((dm.widthPixels - boardSize) * 0.5).toInt()
        boardY = ((dm.heightPixels - boardSize) * 0.48).toInt()

        val flag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val gridParams = WindowManager.LayoutParams(
            boardSize, boardSize, flag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        gridParams.gravity = Gravity.TOP or Gravity.START
        gridParams.x = boardX
        gridParams.y = boardY

        val gridView = object : View(this) {
            val linePaint = Paint().apply {
                color = Color.argb(180, 0, 255, 136)
                strokeWidth = 3f
                style = Paint.Style.STROKE
            }
            val arrowPaint = Paint().apply {
                color = Color.argb(230, 0, 240, 255)
                strokeWidth = 14f
                strokeCap = Paint.Cap.ROUND
                style = Paint.Style.STROKE
            }
            override fun onDraw(canvas: Canvas) {
                super.onDraw(canvas)
                val cell = width / 8f
                if (!boardLocked) {
                    canvas.drawRect(2f, 2f, width - 2f, height - 2f, linePaint)
                    for (i in 1..7) {
                        canvas.drawLine(i * cell, 0f, i * cell, height.toFloat(), linePaint)
                        canvas.drawLine(0f, i * cell, width.toFloat(), i * cell, linePaint)
                    }
                }
                val f = arrowFrom
                val t = arrowTo
                if (f != null && t != null) {
                    val x1 = (f.second + 0.5f) * cell
                    val y1 = (f.first + 0.5f) * cell
                    val x2 = (t.second + 0.5f) * cell
                    val y2 = (t.first + 0.5f) * cell
                    canvas.drawLine(x1, y1, x2, y2, arrowPaint)
                    canvas.drawCircle(x2, y2, 18f, arrowPaint)
                }
            }
        }

        val scaleDetector = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            override fun onScale(detector: ScaleGestureDetector): Boolean {
                if (boardLocked) return false
                boardSize = (boardSize * detector.scaleFactor).toInt().coerceIn(450, dm.widthPixels)
                gridParams.width = boardSize
                gridParams.height = boardSize
                wManager.updateViewLayout(gridView, gridParams)
                gridView.invalidate()
                return true
            }
        })

        var ix = 0; var iy = 0; var tx = 0f; var ty = 0f
        gridView.setOnTouchListener { _, e ->
            if (boardLocked) return@setOnTouchListener false
            scaleDetector.onTouchEvent(e)
            if (e.pointerCount == 1) {
                if (e.action == MotionEvent.ACTION_DOWN) {
                    ix = gridParams.x; iy = gridParams.y; tx = e.rawX; ty = e.rawY
                } else if (e.action == MotionEvent.ACTION_MOVE) {
                    boardX = ix + (e.rawX - tx).toInt()
                    boardY = iy + (e.rawY - ty).toInt()
                    gridParams.x = boardX
                    gridParams.y = boardY
                    wManager.updateViewLayout(gridView, gridParams)
                }
            }
            true
        }
        wManager.addView(gridView, gridParams)
        boardOverlay = gridView

        val pParams = WindowManager.LayoutParams(
            (dm.widthPixels * 0.94).toInt(),
            WindowManager.LayoutParams.WRAP_CONTENT,
            flag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        )
        pParams.gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
        pParams.y = 70

        val bg = GradientDrawable()
        bg.setColor(0xEE090D18.toInt())
        bg.cornerRadius = 22f
        bg.setStroke(3, 0xFF00FF88.toInt())

        val panel = LinearLayout(this)
        panel.orientation = LinearLayout.VERTICAL
        panel.background = bg
        panel.setPadding(16, 10, 16, 10)

        val statusTv = TextView(this)
        statusTv.text = "Наведи сетку на доску, выбери свой цвет и жми «Старт»"
        statusTv.textSize = 11f
        statusTv.setTextColor(0xFF00F0FF.toInt())

        val row = LinearLayout(this)
        row.orientation = LinearLayout.HORIZONTAL

        val btnLock = Button(this)
        btnLock.text = "Старт"
        btnLock.textSize = 11f
        btnLock.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnLock.setOnClickListener {
            boardLocked = !boardLocked
            if (boardLocked) {
                btnLock.text = "Сетка"
                gridParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                resetStartingBoard()
                captureCellBaseline()
                if (playAsWhite) {
                    statusTv.text = "GM 3000 (Белые): Делаю первый ход..."
                    computeAndMakeGrandmasterMove(statusTv)
                } else {
                    statusTv.text = "GM 3000 (Чёрные): Жду ход бота..."
                }
                startAutoWatcher(statusTv)
            } else {
                btnLock.text = "Старт"
                gridParams.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                statusTv.text = "Подгони сетку под доску (2 пальца — размер)"
            }
            wManager.updateViewLayout(gridView, gridParams)
            gridView.invalidate()
        }

        val btnSide = Button(this)
        btnSide.text = "Я: Белые"
        btnSide.textSize = 11f
        btnSide.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnSide.setOnClickListener {
            playAsWhite = !playAsWhite
            btnSide.text = if (playAsWhite) "Я: Белые" else "Я: Чёрн"
        }

        val btnForce = Button(this)
        btnForce.text = "Ход ИИ"
        btnForce.textSize = 11f
        btnForce.layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        btnForce.setOnClickListener {
            if (!isThinking) {
                detectOpponentMoveFromScreen()
                computeAndMakeGrandmasterMove(statusTv)
            }
        }

        val btnClose = Button(this)
        btnClose.text = "X"
        btnClose.textSize = 11f
        btnClose.setOnClickListener {
            boardLocked = false
            try { wManager.removeView(panel) } catch (e: Exception) {}
            try { wManager.removeView(gridView) } catch (e: Exception) {}
            panelView = null
            boardOverlay = null
            stopService(Intent(this, ChessVisionService::class.java))
        }

        row.addView(btnLock)
        row.addView(btnSide)
        row.addView(btnForce)
        row.addView(btnClose)

        panel.addView(statusTv)
        panel.addView(row)
        wManager.addView(panel, pParams)
        panelView = panel
    } private fun captureCellBaseline() {
        val bmp = ChessVisionService.latestFrame ?: return
        val cell = boardSize / 8f
        for (r in 0..7) {
            for (c in 0..7) {
                val cx = (boardX + (c + 0.5f) * cell).toInt().coerceIn(0, bmp.width - 1)
                val cy = (boardY + (r + 0.5f) * cell).toInt().coerceIn(0, bmp.height - 1)
                val px = bmp.getPixel(cx, cy)
                prevCellLums[r][c] = (Color.red(px) * 0.3f + Color.green(px) * 0.59f + Color.blue(px) * 0.11f)
            }
        }
    }

    private fun detectOpponentMoveFromScreen(): Boolean {
        val bmp = ChessVisionService.latestFrame ?: return false
        val cell = boardSize / 8f
        val changed = mutableListOf<Triple<Int, Int, Float>>()

        for (r in 0..7) {
            for (c in 0..7) {
                val cx = (boardX + (c + 0.5f) * cell).toInt().coerceIn(0, bmp.width - 1)
                val cy = (boardY + (r + 0.5f) * cell).toInt().coerceIn(0, bmp.height - 1)
                val px = bmp.getPixel(cx, cy)
                val lum = (Color.red(px) * 0.3f + Color.green(px) * 0.59f + Color.blue(px) * 0.11f)
                val diff = abs(lum - prevCellLums[r][c])
                if (diff > 14f) {
                    changed.add(Triple(r, c, diff))
                }
            }
        }

        if (changed.size < 2) return false
        changed.sortByDescending { it.third }
        val p1 = changed[0]
        val p2 = changed[1]

        val c1 = board[p1.first][p1.second]
        val c2 = board[p2.first][p2.second]
        val oppIsWhite = !playAsWhite

        val p1IsOpp = if (oppIsWhite) c1.isUpperCase() else c1.isLowerCase()
        val p2IsOpp = if (oppIsWhite) c2.isUpperCase() else c2.isLowerCase()

        if (p1IsOpp && !p2IsOpp) {
            applyMoveOnInternalBoard(p1.first, p1.second, p2.first, p2.second)
            return true
        } else if (p2IsOpp && !p1IsOpp) {
            applyMoveOnInternalBoard(p2.first, p2.second, p1.first, p1.second)
            return true
        }
        return false
    }

    private fun applyMoveOnInternalBoard(r1: Int, c1: Int, r2: Int, c2: Int) {
        val piece = board[r1][c1]
        board[r1][c1] = '.'
        val lastRow = if (playAsWhite) 0 else 7
        val firstRow = if (playAsWhite) 7 else 0
        if (piece == 'P' && r2 == lastRow) board[r2][c2] = 'Q'
        else if (piece == 'p' && r2 == firstRow) board[r2][c2] = 'q'
        else board[r2][c2] = piece
    }

    private fun buildFEN(): String {
        val sb = StringBuilder()
        for (idx in 0..7) {
            val r = if (playAsWhite) idx else (7 - idx)
            var empty = 0
            for (cIdx in 0..7) {
                val c = if (playAsWhite) cIdx else (7 - cIdx)
                val ch = board[r][c]
                if (ch == '.') empty++
                else {
                    if (empty > 0) { sb.append(empty); empty = 0 }
                    sb.append(ch)
                }
            }
            if (empty > 0) sb.append(empty)
            if (idx < 7) sb.append('/')
        }
        sb.append(if (playAsWhite) " w KQkq - 0 1" else " b KQkq - 0 1")
        return sb.toString()
    }

    private fun startAutoWatcher(statusTv: TextView) {
        handler.postDelayed(object : Runnable {
            override fun run() {
                if (!boardLocked) return
                if (!isThinking) {
                    if (detectOpponentMoveFromScreen()) {
                        computeAndMakeGrandmasterMove(statusTv)
                    }
                }
                handler.postDelayed(this, 1000L)
            }
        }, 1200L)
    }

    private fun computeAndMakeGrandmasterMove(statusTv: TextView) {
        if (isThinking) return
        isThinking = true
        val fen = buildFEN()

        Thread {
            var bestMoveUci = ""
            var evalText = "GM 3000+"
            try {
                val encodedFen = URLEncoder.encode(fen, "UTF-8")
                val lichessBase = String(Base64.decode("aHR0cHM6Ly9saWNoZXNzLm9yZy9hcGkvY2xvdWQtZXZhbD9mZW49", Base64.DEFAULT))
                val url = URL(lichessBase + encodedFen + "&multiPv=1")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.connectTimeout = 4000
                conn.readTimeout = 5000
                if (conn.responseCode == 200) {
                    val resp = JSONObject(conn.inputStream.bufferedReader().readText())
                    val pvs = resp.optJSONArray("pvs")
                    if (pvs != null && pvs.length() > 0) {
                        val moves = pvs.getJSONObject(0).optString("moves", "")
                        bestMoveUci = moves.split(" ").firstOrNull() ?: ""
                        val cp = pvs.getJSONObject(0).optInt("cp", 0)
                        evalText = String.format("Оценка: %+.1f", cp / 100.0)
                    }
                }
            } catch (e: Exception) {}

            if (bestMoveUci.length < 4) {
                try {
                    val apiUrl = String(Base64.decode("aHR0cHM6Ly9nZW4ucG9sbGluYXRpb25zLmFpL3YxL2NoYXQvY29tcGxldGlvbnM=", Base64.DEFAULT))
                    val key = "sk_qwKV6FlQMuxpw187l4w9dZsXyCjCezyA"
                    val body = JSONObject()
                    body.put("model", "openai-fast")
                    body.put("reasoning_effort", "none")
                    val msgs = JSONArray()
                    val m = JSONObject()
                    m.put("role", "user")
                    m.put("content", "You are a 3000 ELO Chess Grandmaster. FEN: $fen. Reply ONLY with one best legal UCI move (e.g. e2e4 or g1f3).")
                    msgs.put(m)
                    body.put("messages", msgs)
                    val c2 = URL(apiUrl).openConnection() as HttpURLConnection
                    c2.requestMethod = "POST"
                    c2.setRequestProperty("Authorization", "Bearer $key")
                    c2.setRequestProperty("Content-Type", "application/json")
                    c2.doOutput = true
                    c2.outputStream.use { it.write(body.toString().toByteArray()) }
                    val r2 = JSONObject(c2.inputStream.bufferedReader().readText())
                    bestMoveUci = r2.getJSONArray("choices").getJSONObject(0)
                        .getJSONObject("message").getString("content").trim().take(4)
                } catch (ex: Exception) {}
            }

            if (bestMoveUci.length >= 4) {
                val fileCol = bestMoveUci[0] - 'a'
                val rankRow = 8 - (bestMoveUci[1] - '0')
                val fileCol2 = bestMoveUci[2] - 'a'
                val rankRow2 = 8 - (bestMoveUci[3] - '0')

                val r1 = if (playAsWhite) rankRow else (7 - rankRow)
                val c1 = if (playAsWhite) fileCol else (7 - fileCol)
                val r2 = if (playAsWhite) rankRow2 else (7 - rankRow2)
                val c2 = if (playAsWhite) fileCol2 else (7 - fileCol2)

                if (r1 in 0..7 && c1 in 0..7 && r2 in 0..7 && c2 in 0..7) {
                    applyMoveOnInternalBoard(r1, c1, r2, c2)
                    arrowFrom = Pair(r1, c1)
                    arrowTo = Pair(r2, c2)

                    handler.post {
                        boardOverlay?.invalidate()
                        statusTv.text = "GM 3000: $bestMoveUci ($evalText)"
                        performTwoTapMove(r1, c1, r2, c2) {
                            handler.postDelayed({
                                captureCellBaseline()
                                isThinking = false
                            }, 750L)
                        }
                    }
                    return@Thread
                }
            }

            handler.post {
                isThinking = false
                statusTv.text = "Жду ход бота (или нажми «Ход ИИ»)"
            }
        }.start()
    }

    private fun performTwoTapMove(r1: Int, c1: Int, r2: Int, c2: Int, onDone: () -> Unit) {
        val cell = boardSize / 8f
        val x1 = boardX + (c1 + 0.5f) * cell
        val y1 = boardY + (r1 + 0.5f) * cell
        val x2 = boardX + (c2 + 0.5f) * cell
        val y2 = boardY + (r2 + 0.5f) * cell

        val p1 = Path(); p1.moveTo(x1, y1)
        val g1 = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p1, 0, 50L)).build()

        dispatchGesture(g1, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                handler.postDelayed({
                    val p2 = Path(); p2.moveTo(x2, y2)
                    val g2 = GestureDescription.Builder().addStroke(GestureDescription.StrokeDescription(p2, 0, 50L)).build()
                    dispatchGesture(g2, object : GestureResultCallback() {
                        override fun onCompleted(gestureDescription: GestureDescription?) { onDone() }
                        override fun onCancelled(gestureDescription: GestureDescription?) { onDone() }
                    }, null)
                }, 140L)
            }
            override fun onCancelled(gestureDescription: GestureDescription?) { onDone() }
        }, null)
    }
}
