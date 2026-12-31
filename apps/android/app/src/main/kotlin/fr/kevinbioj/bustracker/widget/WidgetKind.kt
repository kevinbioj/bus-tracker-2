package fr.kevinbioj.bustracker.widget

import androidx.annotation.StringRes
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string

enum class WidgetKind(@StringRes private val titleId: Int, val provider: Class<out DeparturesWidget>) {
	STOP(R.string.widget_stop, StopDeparturesWidget::class.java),
	LINE(R.string.widget_line, LineDeparturesWidget::class.java),
	;

	val title: String get() = string(titleId)
}
