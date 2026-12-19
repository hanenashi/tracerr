package io.github.hanenashi.tracerr

internal class EditHistory {
    class Edit(val bytes: Long = 0, val undo: () -> Unit, val redo: () -> Unit)

    private data class Entry(val edit: Edit, val before: Long, val after: Long)
    private val past = ArrayDeque<Entry>()
    private val future = ArrayDeque<Entry>()
    private var nextRevision = 0L
    var revision = 0L
        private set
    var bytes = 0L
        private set
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(edit: Edit) {
        while (future.isNotEmpty()) bytes -= future.removeLast().edit.bytes
        val entry = Entry(edit, revision, ++nextRevision)
        past.addLast(entry)
        revision = entry.after
        bytes += edit.bytes
        // Keep the most recent edit even when its rollback is larger than the budget.
        while (past.size > 1 && (past.size > 32 || bytes > 12 * 1024 * 1024)) {
            bytes -= past.removeFirst().edit.bytes
        }
    }

    fun undo() {
        val edit = past.removeLastOrNull() ?: return
        edit.edit.undo()
        revision = edit.before
        future.addLast(edit)
    }

    fun redo() {
        val edit = future.removeLastOrNull() ?: return
        edit.edit.redo()
        revision = edit.after
        past.addLast(edit)
    }
}
