package com.raj.rajbackup

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.webkit.MimeTypeMap
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * RajBackup V1 - dukaan-style OTG phone-to-phone backup, bina root.
 *
 * Customer phone (ya OTG pendrive / memory card) Android ke system folder
 * picker (Storage Access Framework) se chuna jata hai. Isliye app ko na
 * internet chahiye, na broad storage permission, na account.
 *
 * Sach ye hai: photo, video, document aur media file copy honge.
 * App data aur WhatsApp chat bina root nahi aa sakta - ye baat UI aur
 * README dono me saaf likhi hai.
 */
class MainActivity : Activity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val ui = Handler(Looper.getMainLooper())

    private lateinit var statusText: TextView
    private lateinit var countsText: TextView
    private lateinit var locationText: TextView
    private lateinit var savedText: TextView
    private lateinit var progressBar: ProgressBar
    private lateinit var backupButton: Button
    private lateinit var restoreButton: Button
    private lateinit var cancelButton: Button

    @Volatile private var busy = false
    @Volatile private var cancelRequested = false

    private var pendingCustomerName: String = "customer"
    private var pendingRestoreLocal: File? = null
    private var pendingRestoreSource: Uri? = null

    private class Stats {
        var copied = 0
        var skipped = 0
        var failed = 0
        var bytes = 0L
        var current = ""
        var lastUiMs = 0L
    }

    companion object {
        private const val REQ_BACKUP_SOURCE = 101
        private const val REQ_RESTORE_SOURCE = 102
        private const val REQ_RESTORE_DEST = 103
        private const val MAX_DEPTH = 14

        private val ALLOWED_EXT = setOf(
            // photo
            "jpg", "jpeg", "png", "webp", "gif", "bmp", "heic", "heif", "dng",
            // video
            "mp4", "mkv", "mov", "avi", "3gp", "webm", "m4v", "ts",
            // audio / voice note
            "mp3", "m4a", "aac", "wav", "ogg", "opus", "flac", "amr",
            // document
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "csv", "rtf", "odt",
            // contacts export + common archives
            "vcf", "zip", "rar", "7z"
        )

        // In folders me kabhi nahi ghusna: system / app-private / cache.
        private val SKIP_DIRS = setOf(
            "android", "cache", "obb", ".cache", ".thumbnails", ".trash",
            "lost.dir", "system volume information"
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        refreshSavedCount()
        setStatus("Taiyaar hai. OTG cable lagao, customer phone unlock karke File Transfer allow karo, phir Backup Lo dabao.")
    }

    // ------------------------------------------------------------------ UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: String, radiusDp: Int = 16): GradientDrawable =
        GradientDrawable().apply {
            setColor(Color.parseColor(color))
            cornerRadius = dp(radiusDp).toFloat()
        }

    private fun label(text: String, size: Float, color: String, bold: Boolean = false): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setLineSpacing(0f, 1.15f)
        }

    private fun card(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded("#1B2027")
        setPadding(dp(18), dp(16), dp(18), dp(16))
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT,
            LinearLayout.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(14) }
    }

    private fun bigButton(text: String, color: String): Button = Button(this).apply {
        this.text = text
        textSize = 22f
        setTypeface(typeface, Typeface.BOLD)
        setTextColor(Color.WHITE)
        isAllCaps = false
        background = rounded(color, 18)
        layoutParams = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(76)
        ).apply { topMargin = dp(14) }
    }

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
            setBackgroundColor(Color.parseColor("#111418"))
        }

        root.addView(label("RajBackup", 34f, "#F2F4F7", bold = true))
        root.addView(label(
            "OTG cable se customer phone ka backup apne phone me lo, reset ke baad wapas daal do. Bina root, bina internet.",
            16f, "#A7B0BC"
        ).apply { setPadding(0, dp(6), 0, 0) })

        val steps = card()
        steps.addView(label("Kaise karna hai", 18f, "#F2F4F7", bold = true))
        steps.addView(label(
            "1. OTG cable se customer phone apne phone se lagao.\n" +
            "2. Customer phone unlock karke File Transfer / Transfer files allow karo.\n" +
            "3. Backup Lo dabao aur khulne wale picker me customer phone (ya pendrive) ka storage chuno.\n" +
            "4. Reset ke baad phone phir lagao, Restore Karo dabao, saved backup chuno, phir customer phone ka storage chuno.",
            15f, "#D7DEE8"
        ).apply { setPadding(0, dp(8), 0, 0) })
        root.addView(steps)

        backupButton = bigButton("Backup Lo", "#1F9D63")
        backupButton.setOnClickListener { askCustomerName() }
        root.addView(backupButton)

        restoreButton = bigButton("Restore Karo", "#2563EB")
        restoreButton.setOnClickListener { askWhichBackup() }
        root.addView(restoreButton)

        cancelButton = Button(this).apply {
            text = "Roko (Cancel)"
            textSize = 16f
            isAllCaps = false
            setTextColor(Color.parseColor("#F2F4F7"))
            background = rounded("#3A2226", 14)
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
            ).apply { topMargin = dp(12) }
            setOnClickListener {
                cancelRequested = true
                setStatus("Rok rahe hain... jo file chal rahi hai wo ruk jayegi.")
            }
        }
        root.addView(cancelButton)

        val status = card()
        status.addView(label("Status", 18f, "#F2F4F7", bold = true))
        statusText = label("", 15f, "#D7DEE8").apply { setPadding(0, dp(8), 0, 0) }
        status.addView(statusText)
        progressBar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            visibility = View.GONE
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(10)
            ).apply { topMargin = dp(12) }
        }
        status.addView(progressBar)
        countsText = label("", 15f, "#A7B0BC").apply { setPadding(0, dp(10), 0, 0) }
        status.addView(countsText)
        locationText = label("", 13f, "#8FA3B8").apply { setPadding(0, dp(8), 0, 0) }
        status.addView(locationText)
        savedText = label("", 14f, "#A7B0BC").apply { setPadding(0, dp(8), 0, 0) }
        status.addView(savedText)
        root.addView(status)

        val note = card()
        note.addView(label("Sach baat - pehle padh lo", 18f, "#FFC857", bold = true))
        note.addView(label(
            "Photo, video, document, file backup hoga. App data aur WhatsApp chat bina root nahi aayega. " +
            "Reset se pehle WhatsApp backup check kar lo. Contacts ke liye customer phone se .vcf export kar lo, wo file backup me aa jayegi.\n\n" +
            "Customer ki permission zaroori hai. Kaam ho jaye to backup customer ke saamne delete kar do.",
            15f, "#E8DCC3"
        ).apply { setPadding(0, dp(8), 0, 0) })
        root.addView(note)

        root.addView(label(
            "RajBackup v1.0.0  -  com.raj.rajbackup  -  offline, no account",
            12f, "#6B7684"
        ).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, 0)
        })

        return ScrollView(this).apply {
            setBackgroundColor(Color.parseColor("#111418"))
            addView(root)
        }
    }

    private fun setStatus(text: String) {
        ui.post { statusText.text = text }
    }

    private fun setBusy(value: Boolean) {
        busy = value
        ui.post {
            backupButton.isEnabled = !value
            restoreButton.isEnabled = !value
            backupButton.alpha = if (value) 0.45f else 1f
            restoreButton.alpha = if (value) 0.45f else 1f
            progressBar.visibility = if (value) View.VISIBLE else View.GONE
            cancelButton.visibility = if (value) View.VISIBLE else View.GONE
            if (value) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    private fun showCounts(stats: Stats, force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - stats.lastUiMs < 400) return
        stats.lastUiMs = now
        val mb = stats.bytes / (1024.0 * 1024.0)
        val current = if (stats.current.length > 70) "..." + stats.current.takeLast(67) else stats.current
        ui.post {
            countsText.text =
                "Files copy: " + stats.copied + "   |   Size: " + String.format(Locale.US, "%.1f", mb) + " MB\n" +
                "Skip: " + stats.skipped + "   |   Fail: " + stats.failed +
                (if (current.isNotEmpty()) "\nAbhi: " + current else "")
        }
    }

    private fun toast(text: String) {
        ui.post { Toast.makeText(this, text, Toast.LENGTH_LONG).show() }
    }

    // ------------------------------------------------------------ pickers

    private fun backupRoot(): File {
        val base = getExternalFilesDir(null) ?: filesDir
        return File(base, "RajBackup").apply { mkdirs() }
    }

    private fun refreshSavedCount() {
        val count = backupRoot().listFiles()?.count { it.isDirectory } ?: 0
        savedText.text = if (count == 0)
            "Is phone me abhi koi saved backup nahi hai."
        else
            "Is phone me saved backup: " + count + " (Restore Karo me list dikhegi)"
        locationText.text = "Backup yahan save hota hai:\n" + backupRoot().absolutePath
    }

    private fun askCustomerName() {
        if (busy) return
        val input = EditText(this).apply {
            hint = "Customer ka naam (jaise Ramesh)"
            setSingleLine(true)
        }
        AlertDialog.Builder(this)
            .setTitle("Backup Lo")
            .setMessage("Customer ka naam likho, taaki baad me backup pehchan sako. Phir picker me customer phone / pendrive ka storage chuno.")
            .setView(input)
            .setPositiveButton("Aage badho") { _, _ ->
                val name = input.text.toString().trim()
                pendingCustomerName = if (name.isEmpty()) "customer" else name
                launchTreePicker(REQ_BACKUP_SOURCE, write = false)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun askWhichBackup() {
        if (busy) return
        val backups = (backupRoot().listFiles()?.filter { it.isDirectory } ?: emptyList())
            .sortedByDescending { it.lastModified() }
        val labels = backups.map { it.name } +
            listOf("Dusri jagah se backup folder chuno (pendrive / dusra phone)")
        AlertDialog.Builder(this)
            .setTitle("Restore Karo - kaunsa backup?")
            .setItems(labels.map { it as CharSequence }.toTypedArray()) { _, which ->
                if (which < backups.size) {
                    pendingRestoreLocal = backups[which]
                    pendingRestoreSource = null
                    setStatus("Backup chuna: " + backups[which].name + "\nAb picker me customer phone (reset ke baad wala) ya pendrive ka storage chuno, jahan files wapas daalni hain.")
                    launchTreePicker(REQ_RESTORE_DEST, write = true)
                } else {
                    pendingRestoreLocal = null
                    pendingRestoreSource = null
                    setStatus("Pehle backup wala folder chuno.")
                    launchTreePicker(REQ_RESTORE_SOURCE, write = false)
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun launchTreePicker(requestCode: Int, write: Boolean) {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (write) addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
            addFlags(Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(intent, requestCode)
        } catch (e: Exception) {
            setStatus("Folder picker khul nahi paya: " + (e.message ?: "unknown error"))
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        @Suppress("DEPRECATION")
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) {
            setStatus("Cancel ho gaya. Koi file copy nahi hui. Dobara try kar sakte ho.")
            return
        }
        // Permission yaad rakhne ki koshish; na mile to bhi is session me chalega.
        try {
            val flags = (data.flags) and
                (Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            if (flags != 0) contentResolver.takePersistableUriPermission(uri, flags)
        } catch (e: Exception) {
            // Kuch MTP devices persist permission nahi dete - koi baat nahi.
        }
        when (requestCode) {
            REQ_BACKUP_SOURCE -> startBackup(uri)
            REQ_RESTORE_SOURCE -> {
                pendingRestoreSource = uri
                setStatus("Backup folder mil gaya. Ab picker me customer phone / pendrive ka storage chuno, jahan files wapas daalni hain.")
                launchTreePicker(REQ_RESTORE_DEST, write = true)
            }
            REQ_RESTORE_DEST -> startRestore(uri)
        }
    }

    // ------------------------------------------------------------- backup

    private fun startBackup(sourceUri: Uri) {
        if (busy) return
        cancelRequested = false
        setBusy(true)
        val stamp = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date())
        var dest = File(backupRoot(), sanitize(pendingCustomerName) + "-" + stamp)
        var n = 1
        while (dest.exists()) {
            dest = File(backupRoot(), sanitize(pendingCustomerName) + "-" + stamp + "-" + n)
            n++
        }
        dest.mkdirs()
        val stats = Stats()
        setStatus("Backup chal raha hai... cable mat nikalo, phone band mat karo.")
        ui.post { locationText.text = "Backup yahan save ho raha hai:\n" + dest.absolutePath }
        executor.execute {
            var error: String? = null
            try {
                val source = DocumentFile.fromTreeUri(this, sourceUri)
                    ?: throw IllegalStateException("Chuna hua storage khul nahi paya")
                copyTreeToLocal(source, dest, 0, stats, HashSet())
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            writeManifest(dest, stats, cancelRequested, error)
            showCounts(stats, force = true)
            setBusy(false)
            ui.post { refreshSavedCount() }
            when {
                cancelRequested -> setStatus("Backup roka gaya. Jo copy hua wo yahan hai:\n" + dest.absolutePath + "\nYe adhoora backup hai - reset se pehle poora backup dobara lo.")
                error != null -> setStatus("Backup me dikkat aayi: " + error + "\nJo copy hua wo yahan hai:\n" + dest.absolutePath)
                stats.copied == 0 -> setStatus("Ek bhi photo/video/document nahi mila. Check karo: customer phone unlock hai? File Transfer allow hai? Picker me sahi storage chuna tha?")
                else -> {
                    setStatus("Backup ho gaya! " + stats.copied + " files save hui.\n" + dest.absolutePath + "\nAb customer phone reset kar sakte ho. WhatsApp chat isme nahi hai - wo alag se check kar lena.")
                    toast("Backup ho gaya: " + stats.copied + " files")
                }
            }
        }
    }

    private fun copyTreeToLocal(
        source: DocumentFile, destDir: File, depth: Int, stats: Stats, visited: MutableSet<String>
    ) {
        if (cancelRequested || depth > MAX_DEPTH) return
        val key = source.uri.toString()
        if (!visited.add(key)) return
        val children = try { source.listFiles() } catch (e: Exception) { stats.failed++; return }
        for (child in children) {
            if (cancelRequested) return
            val name = child.name ?: continue
            try {
                if (child.isDirectory) {
                    if (isSkippedDir(name)) { stats.skipped++; continue }
                    val sub = File(destDir, sanitize(name))
                    sub.mkdirs()
                    copyTreeToLocal(child, sub, depth + 1, stats, visited)
                } else if (child.isFile) {
                    if (!isAllowedFile(name)) { stats.skipped++; continue }
                    stats.current = name
                    showCounts(stats)
                    val target = uniqueFile(destDir, sanitize(name))
                    val input = contentResolver.openInputStream(child.uri)
                    if (input == null) { stats.failed++; continue }
                    val written = input.use { ins ->
                        FileOutputStream(target).use { out -> streamCopy(ins, out) }
                    }
                    if (written < 0) {
                        target.delete()
                        stats.failed++
                    } else {
                        stats.copied++
                        stats.bytes += written
                    }
                    showCounts(stats)
                }
            } catch (e: Exception) {
                stats.failed++
            }
        }
    }

    private fun writeManifest(dest: File, stats: Stats, cancelled: Boolean, error: String?) {
        val date = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val mb = stats.bytes / (1024.0 * 1024.0)
        val txt = StringBuilder()
            .append("RajBackup manifest\n")
            .append("Customer: ").append(pendingCustomerName).append("\n")
            .append("Date: ").append(date).append("\n")
            .append("Files copied: ").append(stats.copied).append("\n")
            .append("Total bytes: ").append(stats.bytes)
            .append(" (").append(String.format(Locale.US, "%.1f", mb)).append(" MB)\n")
            .append("Skipped: ").append(stats.skipped).append("\n")
            .append("Failed: ").append(stats.failed).append("\n")
            .append("Cancelled: ").append(cancelled).append("\n")
            .append("Error: ").append(error ?: "none").append("\n")
            .append("Note: Photo/video/document/media only. App data and WhatsApp chat are NOT in this backup (no root).\n")
            .toString()
        val json = "{\"app\":\"RajBackup\",\"version\":\"1.0.0\"," +
            "\"customer\":\"" + jsonEscape(pendingCustomerName) + "\"," +
            "\"date\":\"" + date + "\"," +
            "\"filesCopied\":" + stats.copied + "," +
            "\"totalBytes\":" + stats.bytes + "," +
            "\"skipped\":" + stats.skipped + "," +
            "\"failed\":" + stats.failed + "," +
            "\"cancelled\":" + cancelled + "}"
        try { File(dest, "manifest.txt").writeText(txt) } catch (e: Exception) { }
        try { File(dest, "manifest.json").writeText(json) } catch (e: Exception) { }
    }

    // ------------------------------------------------------------ restore

    private fun startRestore(destUri: Uri) {
        if (busy) return
        val local = pendingRestoreLocal
        val sourceUri = pendingRestoreSource
        if (local == null && sourceUri == null) {
            setStatus("Pehle Restore Karo dabakar backup chuno.")
            return
        }
        cancelRequested = false
        setBusy(true)
        val stats = Stats()
        setStatus("Restore chal raha hai... cable mat nikalo. Jo file pehle se hai wo skip hogi, overwrite nahi hogi.")
        executor.execute {
            var error: String? = null
            try {
                val dest = DocumentFile.fromTreeUri(this, destUri)
                    ?: throw IllegalStateException("Destination storage khul nahi paya")
                if (local != null) {
                    copyLocalToTree(local, dest, 0, stats)
                } else if (sourceUri != null) {
                    val source = DocumentFile.fromTreeUri(this, sourceUri)
                        ?: throw IllegalStateException("Backup folder khul nahi paya")
                    copyTreeToTree(source, dest, 0, stats, HashSet())
                }
            } catch (e: Exception) {
                error = e.message ?: e.javaClass.simpleName
            }
            showCounts(stats, force = true)
            setBusy(false)
            when {
                cancelRequested -> setStatus("Restore roka gaya. " + stats.copied + " files wapas gayi, " + stats.skipped + " skip hui.")
                error != null -> setStatus("Restore me dikkat aayi: " + error + "\n" + stats.copied + " files wapas gayi, " + stats.skipped + " skip, " + stats.failed + " fail.")
                stats.copied == 0 && stats.skipped > 0 -> setStatus("Sab files pehle se wahan thi, isliye sab skip ho gayi. Kuch overwrite nahi hua.")
                stats.copied == 0 -> setStatus("Ek bhi file wapas nahi gayi. Check karo: customer phone unlock hai? File Transfer allow hai? Sahi storage chuna tha?")
                else -> {
                    setStatus("Restore ho gaya! " + stats.copied + " files wapas gayi, " + stats.skipped + " skip (pehle se thi), " + stats.failed + " fail.\nCustomer ko photo/video kholkar dikha do, phir is phone se backup delete kar do.")
                    toast("Restore ho gaya: " + stats.copied + " files")
                }
            }
        }
    }

    private fun copyLocalToTree(sourceDir: File, destDir: DocumentFile, depth: Int, stats: Stats) {
        if (cancelRequested || depth > MAX_DEPTH) return
        val children = sourceDir.listFiles() ?: return
        for (child in children) {
            if (cancelRequested) return
            try {
                if (child.isDirectory) {
                    val sub = findOrCreateDir(destDir, child.name)
                    if (sub == null) { stats.failed++; continue }
                    copyLocalToTree(child, sub, depth + 1, stats)
                } else {
                    if (depth == 0 && (child.name == "manifest.txt" || child.name == "manifest.json")) {
                        stats.skipped++; continue
                    }
                    if (destDir.findFile(child.name) != null) { stats.skipped++; continue }
                    stats.current = child.name
                    showCounts(stats)
                    val created = destDir.createFile(mimeFor(child.name), child.name)
                    if (created == null) { stats.failed++; continue }
                    val output = contentResolver.openOutputStream(created.uri)
                    if (output == null) { stats.failed++; continue }
                    val written = FileInputStream(child).use { ins ->
                        output.use { out -> streamCopy(ins, out) }
                    }
                    if (written < 0) stats.failed++ else { stats.copied++; stats.bytes += written }
                    showCounts(stats)
                }
            } catch (e: Exception) {
                stats.failed++
            }
        }
    }

    private fun copyTreeToTree(
        source: DocumentFile, destDir: DocumentFile, depth: Int, stats: Stats, visited: MutableSet<String>
    ) {
        if (cancelRequested || depth > MAX_DEPTH) return
        if (!visited.add(source.uri.toString())) return
        val children = try { source.listFiles() } catch (e: Exception) { stats.failed++; return }
        for (child in children) {
            if (cancelRequested) return
            val name = child.name ?: continue
            try {
                if (child.isDirectory) {
                    if (isSkippedDir(name)) { stats.skipped++; continue }
                    val sub = findOrCreateDir(destDir, sanitize(name))
                    if (sub == null) { stats.failed++; continue }
                    copyTreeToTree(child, sub, depth + 1, stats, visited)
                } else if (child.isFile) {
                    if (depth == 0 && (name == "manifest.txt" || name == "manifest.json")) {
                        stats.skipped++; continue
                    }
                    val safeName = sanitize(name)
                    if (destDir.findFile(safeName) != null) { stats.skipped++; continue }
                    stats.current = name
                    showCounts(stats)
                    val created = destDir.createFile(mimeFor(name), safeName)
                    if (created == null) { stats.failed++; continue }
                    val input = contentResolver.openInputStream(child.uri)
                    val output = contentResolver.openOutputStream(created.uri)
                    if (input == null || output == null) {
                        input?.close(); output?.close(); stats.failed++; continue
                    }
                    val written = input.use { ins -> output.use { out -> streamCopy(ins, out) } }
                    if (written < 0) stats.failed++ else { stats.copied++; stats.bytes += written }
                    showCounts(stats)
                }
            } catch (e: Exception) {
                stats.failed++
            }
        }
    }

    private fun findOrCreateDir(parent: DocumentFile, name: String): DocumentFile? {
        val existing = parent.findFile(name)
        if (existing != null) return if (existing.isDirectory) existing else null
        return parent.createDirectory(name)
    }

    // ------------------------------------------------------------- helpers

    /** Streaming copy. Cancel ho to -1, warna total bytes. */
    private fun streamCopy(input: InputStream, output: OutputStream): Long {
        val buffer = ByteArray(128 * 1024)
        var total = 0L
        while (true) {
            if (cancelRequested) return -1
            val read = input.read(buffer)
            if (read <= 0) break
            output.write(buffer, 0, read)
            total += read
        }
        output.flush()
        return total
    }

    private fun isSkippedDir(name: String): Boolean {
        val lower = name.lowercase(Locale.US)
        return lower in SKIP_DIRS || name.startsWith(".")
    }

    private fun isAllowedFile(name: String): Boolean {
        if (name.startsWith(".")) return false
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return ext in ALLOWED_EXT
    }

    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().trim('.')
        return if (cleaned.isEmpty()) "file" else cleaned.take(120)
    }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = name.substringBeforeLast('.', name)
        val ext = name.substringAfterLast('.', "")
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, if (ext.isEmpty()) base + " (" + i + ")" else base + " (" + i + ")." + ext)
            i++
        }
        return candidate
    }

    private fun mimeFor(name: String): String {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.US)
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext)
            ?: "application/octet-stream"
    }

    private fun jsonEscape(text: String): String =
        text.replace("\\", "\\\\").replace("\"", "\\\"")

    override fun onDestroy() {
        cancelRequested = true
        executor.shutdownNow()
        super.onDestroy()
    }
}
