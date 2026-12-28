package ai.mohammad.assistant

import android.app.AlertDialog
import android.content.Context

object AlertDialogHelper {
    fun confirm(context: Context, title: String, message: String, onConfirm: () -> Unit) {
        AlertDialog.Builder(context)
            .setTitle(title)
            .setMessage(message)
            .setNegativeButton("انصراف", null)
            .setPositiveButton("تأیید") { _, _ -> onConfirm() }
            .show()
    }
}
