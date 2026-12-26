package com.astraedus.nudge.ui.components

import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequesterModifierNode
import androidx.compose.ui.focus.requestFocus
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import kotlinx.coroutines.launch

/**
 * Focuses the text field this is put on as soon as the field is on screen, and raises the keyboard.
 * For a dialog that opens ready to type.
 *
 * Use this instead of `remember { FocusRequester() }` plus a `LaunchedEffect` that calls
 * `requestFocus()`. A dialog composes its content in its own window, which can attach after the
 * caller's effects have already run. An effect written next to the `AlertDialog(...)` call then asks
 * a `FocusRequester` whose field does not exist yet, and `FocusRequester.requestFocus()` throws
 * "FocusRequester is not initialized". That crashed the Nuke "Save as profile" dialog on a Vivo
 * V2048, Android 11, in 1.40.0 (Play crash group b5f0c29f, kaizen K025); whether it happens depends
 * on which of the two runs first, so most phones never show it.
 *
 * Here the request belongs to the field's own modifier node. It is made only after that node is
 * attached, from the node's own scope, so it runs in whichever window the field is in. The node form
 * of `requestFocus()` returns false when there is nothing to focus instead of throwing.
 */
fun Modifier.focusOnShow(): Modifier = this then FocusOnShowElement

private data object FocusOnShowElement : ModifierNodeElement<FocusOnShowNode>() {
    override fun create() = FocusOnShowNode()
    override fun update(node: FocusOnShowNode) = Unit
}

private class FocusOnShowNode :
    Modifier.Node(), FocusRequesterModifierNode, CompositionLocalConsumerModifierNode {

    override fun onAttach() {
        // Launched, not called: it runs after this composition pass is applied, when the field's
        // own focus target (a child of this node) is attached too.
        coroutineScope.launch {
            if (requestFocus()) currentValueOf(LocalSoftwareKeyboardController)?.show()
        }
    }
}
