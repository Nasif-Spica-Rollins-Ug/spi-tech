package com.spitech.abbie

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.documentfile.provider.DocumentFile

/** SAF-based file browser; media playback and music-library scanning are not part of Abbie. */
class FileManagerActivity : Activity() {
    private val folderStack = mutableListOf<DocumentFile>()
    private lateinit var root: LinearLayout
    private lateinit var folderView: LinearLayout
    private lateinit var status: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    private fun buildUi() {
        val scroll = ScrollView(this).apply {
            setBackgroundColor(0xFF090E1A.toInt())
            isFillViewport = true
        }
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18), dp(22), dp(18), dp(28))
        }
        scroll.addView(root)
        setContentView(scroll)
        root.addView(TextView(this).apply {
            text = getString(R.string.abbie_files_title)
            textSize = 28f
            setTextColor(0xFFF3F5FF.toInt())
            setTypeface(null, android.graphics.Typeface.BOLD)
        })
        root.addView(TextView(this).apply {
            text = getString(R.string.abbie_files_description)
            textSize = 13f
            setTextColor(0xFF9BA8C0.toInt())
            setPadding(0, dp(6), 0, dp(14))
        })
        root.addView(Button(this).apply {
            text = getString(R.string.abbie_files_choose_folder)
            isAllCaps = false
            setOnClickListener { chooseFolder() }
        }, LinearLayout.LayoutParams(-1, dp(48)))
        status = TextView(this).apply {
            text = getString(R.string.abbie_files_choose_prompt)
            textSize = 12f
            setTextColor(0xFF9BA8C0.toInt())
            setPadding(0, dp(12), 0, dp(10))
        }
        root.addView(status)
        folderView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(folderView, LinearLayout.LayoutParams(-1, -2))
    }

    private fun chooseFolder() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or
                Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
                Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION
        )
        try {
            startActivityForResult(intent, REQUEST_FOLDER)
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.abbie_files_folder_picker_error), Toast.LENGTH_SHORT).show()
        }
    }

    @Deprecated("Legacy result callback supports Android 10")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_FOLDER || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        val readGranted = data.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0
        val writeGranted = data.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0
        if (!readGranted && !writeGranted) {
            status.text = getString(R.string.abbie_files_persist_error)
            return
        }
        try {
            when {
                readGranted && writeGranted -> contentResolver.takePersistableUriPermission(
                    uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                )
                readGranted -> contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                else -> contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
            }
        } catch (_: SecurityException) {
            status.text = getString(R.string.abbie_files_persist_error)
            return
        }
        val folder = DocumentFile.fromTreeUri(this, uri)
        if (folder == null || !folder.isDirectory) {
            status.text = getString(R.string.abbie_files_invalid_folder)
            return
        }
        folderStack.clear()
        folderStack.add(folder)
        renderFolder()
    }

    private fun renderFolder() {
        folderView.removeAllViews()
        val folder = folderStack.lastOrNull() ?: return
        status.text = folder.name ?: getString(R.string.abbie_files_selected_folder)
        if (folderStack.size > 1) {
            addAction(getString(R.string.abbie_files_parent_folder)) {
                folderStack.removeAt(folderStack.lastIndex)
                renderFolder()
            }
        }
        val children = try {
            folder.listFiles().sortedWith(
                compareByDescending<DocumentFile> { it.isDirectory }
                    .thenBy { it.name?.lowercase().orEmpty() }
            )
        } catch (_: SecurityException) {
            status.text = getString(R.string.abbie_files_access_denied)
            emptyList()
        } catch (_: Exception) {
            status.text = getString(R.string.abbie_files_read_error)
            emptyList()
        }
        if (children.isEmpty()) {
            addLabel(getString(R.string.abbie_files_empty_folder))
            return
        }
        children.take(500).forEach { child ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(8), dp(11), dp(8), dp(11))
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (child.isDirectory) {
                        folderStack.add(child)
                        renderFolder()
                    } else openFile(child)
                }
            }
            row.addView(TextView(this).apply {
                text = if (child.isDirectory) "📁" else "📄"
                textSize = 20f
            }, LinearLayout.LayoutParams(dp(38), -2))
            row.addView(TextView(this).apply {
                text = child.name ?: getString(R.string.abbie_files_unnamed_item)
                textSize = 13f
                setTextColor(0xFFF3F5FF.toInt())
                maxLines = 2
            }, LinearLayout.LayoutParams(0, -2, 1f))
            folderView.addView(row)
            folderView.addView(View(this).apply {
                setBackgroundColor(0x334C5C7D)
            }, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun addAction(label: String, action: () -> Unit) {
        folderView.addView(Button(this).apply {
            text = label
            isAllCaps = false
            setOnClickListener { action() }
        }, LinearLayout.LayoutParams(-1, dp(44)))
    }

    private fun addLabel(label: String) {
        folderView.addView(TextView(this).apply {
            text = label
            textSize = 12f
            setTextColor(0xFF9BA8C0.toInt())
            setPadding(dp(4), dp(12), dp(4), dp(12))
        })
    }

    private fun openFile(file: DocumentFile) {
        try {
            startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(file.uri, file.type ?: "*/*")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            )
        } catch (_: Exception) {
            Toast.makeText(this, getString(R.string.abbie_files_open_error), Toast.LENGTH_SHORT).show()
        }
    }

    companion object {
        private const val REQUEST_FOLDER = 702
    }
}
