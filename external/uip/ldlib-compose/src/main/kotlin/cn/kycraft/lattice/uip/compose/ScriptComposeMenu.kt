package cn.kycraft.lattice.uip.compose

import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import com.lowdragmc.lowdraglib2.gui.sync.bindings.impl.DataBindingBuilder
import com.lowdragmc.lowdraglib2.gui.ui.UIElement
import com.lowdragmc.lowdraglib2.gui.ui.compose.Box
import com.lowdragmc.lowdraglib2.gui.ui.compose.Button
import com.lowdragmc.lowdraglib2.gui.ui.compose.Column
import com.lowdragmc.lowdraglib2.gui.ui.compose.ComposeElement
import com.lowdragmc.lowdraglib2.gui.ui.compose.ProgressBar
import com.lowdragmc.lowdraglib2.gui.ui.compose.Row
import com.lowdragmc.lowdraglib2.gui.ui.compose.Selector
import com.lowdragmc.lowdraglib2.gui.ui.compose.Switch
import com.lowdragmc.lowdraglib2.gui.ui.compose.Text
import com.lowdragmc.lowdraglib2.gui.ui.compose.TextField
import com.lowdragmc.lowdraglib2.gui.ui.compose.UIElementNode
import com.lowdragmc.lowdraglib2.gui.ui.layout.px
import cn.kycraft.lattice.scripting.game.ScriptMenuDefinition.*
import cn.kycraft.lattice.uip.ldlib.LdScriptMenuProvider
import net.minecraft.network.chat.Component
import java.util.function.Consumer
import java.util.function.Function

internal object ScriptComposeMenu {
    @JvmStatic
    fun build(
        nodes: List<Node>, client: Boolean, action: Consumer<String>, progress: Function<String, Float>,
        input: Consumer<ControlInput>
    ): UIElement {
        val progressState = HashMap<String, MutableState<Float>>()
        val controlState = HashMap<String, MutableState<String>>()
        val container = UIElement()
        val host = ComposeElement()
        registerProgress(container, nodes, client, progress, progressState)
        if (client) host.setContent {
            Column { render(nodes, action, input, progressState, controlState) }
        }
        return container.addChild(host)
    }

    private fun registerProgress(
        container: UIElement, nodes: List<Node>, client: Boolean,
        progress: Function<String, Float>, state: MutableMap<String, MutableState<Float>>
    ) {
        for (node in nodes) {
            when (node) {
                is Group -> registerProgress(container, node.children(), client, progress, state)
                is Progress -> {
                    if (node.id().isEmpty()) continue
                    val value = mutableStateOf(node.value())
                    state[node.id()] = value
                    container.addSyncValue(DataBindingBuilder.floatValS2C { progress.apply(node.id()) }
                        .name(node.id())
                        .onRemoteSyncReceived { value.value = it }
                        .build(client).syncValue)
                }
                else -> Unit
            }
        }
    }

    @Composable
    private fun render(
        nodes: List<Node>, action: Consumer<String>, input: Consumer<ControlInput>, progress: Map<String, MutableState<Float>>,
        controls: MutableMap<String, MutableState<String>>
    ) {
        for (node in nodes) {
            when (node) {
                is Group -> if (node.row()) {
                    Row { render(node.children(), action, input, progress, controls) }
                } else {
                    Column { render(node.children(), action, input, progress, controls) }
                }
                is Text -> Text(node.text())
                is Button -> Button(onClick = { action.accept(node.id()) }, text = node.label(), id = node.id())
                is Progress -> ProgressBar(progress[node.id()]?.value ?: node.value(), layout = {
                    width(node.width().px)
                    height(node.height().px)
                }, id = node.id())
                is Control -> renderControl(node, input, controls)
                is Spacer -> Box(layout = {
                    width(node.width().px)
                    height(node.height().px)
                })
                is ItemSlot -> error("Inventory slots must remain outside the Compose subtree")
                is Composition -> error("Nested Compose subtrees are not supported")
                is Image -> UIElementNode(factory = { LdScriptMenuProvider.image(node) })
                is ItemIcon -> UIElementNode(factory = { LdScriptMenuProvider.itemIcon(node) })
            }
        }
    }

    @Composable
    private fun renderControl(
        control: Control, input: Consumer<ControlInput>, controls: MutableMap<String, MutableState<String>>
    ) {
        val state = controls.getOrPut(control.id()) { mutableStateOf(control.initial()) }
        val change: (String) -> Unit = { value ->
            if (value != state.value) {
                state.value = value
                input.accept(ControlInput(control.id(), value))
            }
        }
        Column {
            Text(control.label())
            when (control.kind()) {
                ControlKind.TEXT -> TextField(state.value, change, validator = control::acceptsText,
                    id = control.id(), layout = { width(control.width().px) })
                ControlKind.TOGGLE -> Switch(state.value.toBoolean(), { change(it.toString()) },
                    id = control.id(), layout = { width(control.width().px) })
                ControlKind.SLIDER -> UIElementNode(factory = {
                    LdScriptMenuProvider.slider(control, change).setNormalizedValue(
                        control.sliderFraction(state.value.toDouble()).toFloat(), false)
                }, id = control.id(), layout = { width(control.width().px) })
                ControlKind.CHOICE -> Selector(state.value, { if (it != null) change(it) },
                    candidates = control.choices(), candidateText = { Component.literal(it) }, id = control.id(),
                    layout = { width(control.width().px) })
            }
        }
    }
}
