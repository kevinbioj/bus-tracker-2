package fr.kevinbioj.bustracker.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import kotlinx.coroutines.launch

/** Léger voile sous le doigt, qui s'efface au relâchement. */
object PressFade : IndicationNodeFactory {
	override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource)

	override fun equals(other: Any?) = other === this

	override fun hashCode() = System.identityHashCode(this)

	private class Node(private val source: InteractionSource) : Modifier.Node(), DrawModifierNode {
		private val shade = Animatable(0f)

		override fun onAttach() {
			coroutineScope.launch {
				source.interactions.collect { interaction ->
					when (interaction) {
						is PressInteraction.Press -> launch { shade.animateTo(1f, tween(60)) }
						is PressInteraction.Release, is PressInteraction.Cancel -> launch { shade.animateTo(0f, tween(250)) }
					}
				}
			}
		}

		override fun ContentDrawScope.draw() {
			drawContent()
			if (shade.value > 0) drawRect(Color.Gray, alpha = 0.18f * shade.value)
		}
	}
}
