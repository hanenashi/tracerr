package io.github.hanenashi.tracerr

internal class EditHistory {
    class Edit(val bytes: Long = 0, val undo: () -> Unit, val redo: () -> Unit)

    private val past = ArrayDeque<Edit>()
    private val future = ArrayDeque<Edit>()
    var bytes = 0L
        private set
    val canUndo get() = past.isNotEmpty()
    val canRedo get() = future.isNotEmpty()

    fun record(edit: Edit) {
        while (future.isNotEmpty()) bytes -= future.removeLast().bytes
        past.addLast(edit)
        bytes += edit.bytes
        // Keep the most recent edit even when its rollback is larger than the budget.
        while (past.size > 1 && (past.size > 32 || bytes > 12 * 1024 * 1024)) {
            bytes -= past.removeFirst().bytes
        }
    }

    fun undo() {
        val edit = past.removeLastOrNull() ?: return
        edit.undo()
        future.addLast(edit)
    }

    fun redo() {
        val edit = future.removeLastOrNull() ?: return
        edit.redo()
        past.addLast(edit)
    }
}
