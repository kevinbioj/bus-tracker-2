package fr.kevinbioj.bustracker.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.FlingBehavior
import androidx.compose.foundation.gestures.ScrollableDefaults
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.pulltorefresh.PullToRefreshDefaults
import androidx.compose.material3.pulltorefresh.rememberPullToRefreshState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import fr.kevinbioj.bustracker.R
import fr.kevinbioj.bustracker.support.string
import kotlinx.coroutines.launch

val LocalBottomBarHeight = compositionLocalOf { 0.dp }

/** Fronton posé au-dessus de la barre de titre, qui en prend la teinte, sombre, et le prolonge. */
class Banner(val color: Color, val content: @Composable () -> Unit)

/**
 * Écran à barre de titre, dont le contenu est une liste. La barre se teinte quand la liste défile dessous ; dans une
 * feuille, elle porte le bouton qui la referme.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Screen(
	/** Texte simple ou `AnnotatedString`, comme le sous-titre ; sans lui, la recherche tient lieu de barre. */
	title: CharSequence?,
	subtitle: CharSequence? = null,
	titleBadge: (@Composable () -> Unit)? = null,
	/** Toucher le titre ou le sous-titre ; sans effet sur un grand titre. */
	onTitleClick: (() -> Unit)? = null,
	/** Grand titre, qui se replie dans la barre quand la liste défile. */
	isLarge: Boolean = false,
	/** Fond teinté, pour des groupes de rangées ; une feuille impose le sien. */
	isGrouped: Boolean = false,
	banner: Banner? = null,
	/** Image posée à même la barre, avant le titre. */
	emblem: (@Composable () -> Unit)? = null,
	actions: (@Composable RowScope.() -> Unit)? = null,
	search: Search? = null,
	/** Ce qui reste en place sous la barre quand la liste défile. */
	header: (@Composable () -> Unit)? = null,
	footer: (@Composable () -> Unit)? = null,
	/** Message centré, à la place d'un contenu vide. */
	overlay: (@Composable () -> Unit)? = null,
	onRefresh: (suspend () -> Unit)? = null,
	state: LazyListState = rememberLazyListState(),
	fling: FlingBehavior = ScrollableDefaults.flingBehavior(),
	content: LazyListScope.() -> Unit,
) {
	val sheet = LocalSheet.current
	val background = sheet?.color ?: if (isGrouped) scheme.surfaceContainer else scheme.surface
	val isScrolled by remember(state) { derivedStateOf { state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0 } }
	val lifted = when {
		// La teinte s'arrêterait sous la poignée, qui n'appartient pas à l'écran.
		sheet?.handleHeight == 0.dp -> background
		sheet == null && !isGrouped -> scheme.surfaceContainer
		else -> scheme.surfaceContainerHigh
	}
	val barColor by animateColorAsState(if (isScrolled) lifted else background, label = "bar")
	val collapse = if (isLarge) TopAppBarDefaults.exitUntilCollapsedScrollBehavior() else null
	val bottomInset = maxOf(
		LocalBottomBarHeight.current,
		WindowInsets.ime.asPaddingValues().calculateBottomPadding(),
		WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
	)
	val padding = PaddingValues(bottom = 16.dp + if (footer == null) bottomInset else 0.dp)

	Column(Modifier.fillMaxSize().background(background).then(if (collapse == null) Modifier else Modifier.nestedScroll(collapse.nestedScrollConnection))) {
		Column(Modifier.fillMaxWidth().background(barColor)) {
			if (title == null) {
				Spacer(if (sheet == null) Modifier.statusBarsPadding().height(8.dp) else Modifier.height(sheet.handleHeight))
			} else {
				WithBanner(banner) { Bar(title, subtitle, titleBadge, onTitleClick, emblem, actions, collapse, isDense = banner != null) }
			}
			if (search != null) {
				// Du même ton que les rangées sur un fond teinté, plus soutenue sur un fond clair.
				val container = if (sheet != null || isGrouped) scheme.surfaceBright else scheme.surfaceContainerHighest
				SearchField(search, container, Modifier.padding(horizontal = 16.dp).padding(bottom = 8.dp))
			}
			header?.invoke()
		}
		Box(Modifier.weight(1f).fillMaxWidth()) {
			Refreshable(onRefresh) { LazyColumn(Modifier.fillMaxSize(), state, padding, flingBehavior = fling, content = content) }
			if (overlay != null) Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { overlay() }
		}
		if (footer != null) Box(Modifier.fillMaxWidth().padding(bottom = bottomInset)) { footer() }
	}
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun Refreshable(onRefresh: (suspend () -> Unit)?, content: @Composable () -> Unit) {
	if (onRefresh == null) {
		content()
		return
	}
	val scope = rememberCoroutineScope()
	val state = rememberPullToRefreshState()
	var isRefreshing by remember { mutableStateOf(false) }
	val refresh: () -> Unit = {
		scope.launch {
			isRefreshing = true
			try {
				onRefresh()
			} finally {
				isRefreshing = false
			}
		}
	}
	PullToRefreshBox(
		isRefreshing, refresh, state = state,
		indicator = { PullToRefreshDefaults.LoadingIndicator(state, isRefreshing, Modifier.align(Alignment.TopCenter)) },
	) { content() }
}

private val CharSequence.annotated: AnnotatedString get() = this as? AnnotatedString ?: AnnotatedString(toString())

@Composable
private fun WithBanner(banner: Banner?, bar: @Composable () -> Unit) {
	val handleHeight = LocalSheet.current?.handleHeight ?: 0.dp
	if (banner == null) {
		Box(Modifier.padding(top = handleHeight)) { bar() }
		return
	}
	DarkTheme {
		Column(Modifier.background(banner.color).padding(top = handleHeight)) {
			Box(Modifier.padding(horizontal = 16.dp)) { banner.content() }
			bar()
		}
	}
}

private val TitleAutoSize = TextAutoSize.StepBased(16.sp, Type.titleLarge.fontSize, 0.5.sp)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Bar(
	title: CharSequence,
	subtitle: CharSequence?,
	titleBadge: (@Composable () -> Unit)?,
	onTitleClick: (() -> Unit)?,
	emblem: (@Composable () -> Unit)?,
	actions: (@Composable RowScope.() -> Unit)?,
	collapse: TopAppBarScrollBehavior?,
	isDense: Boolean,
) {
	val back = LocalBack.current
	val dismiss = LocalDismiss.current
	val insets = if (LocalSheet.current == null) TopAppBarDefaults.windowInsets else WindowInsets(0)
	// C'est l'écran qui teinte la barre, avec ce qu'il y accroche.
	val colors = TopAppBarDefaults.topAppBarColors(containerColor = Color.Transparent, scrolledContainerColor = Color.Transparent)
	val navigationIcon = @Composable { if (back != null) BarButton(string(R.string.back), Symbols.back, back) }
	val allActions: @Composable RowScope.() -> Unit = {
		actions?.invoke(this)
		if (dismiss != null) BarButton(string(R.string.close), Symbols.close, dismiss)
	}
	if (collapse != null) {
		LargeTopAppBar(
			{ Text(title.annotated, maxLines = 1, overflow = TextOverflow.Ellipsis) },
			navigationIcon = navigationIcon, actions = allActions, windowInsets = insets, colors = colors, scrollBehavior = collapse,
		)
		return
	}
	TopAppBar(
		title = {
			Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
				emblem?.invoke()
				Column(
					Modifier.weight(1f)
						.then(if (onTitleClick == null) Modifier else Modifier.clip(MaterialTheme.shapes.small).tappable(onClick = onTitleClick)),
				) {
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
						Text(
							title.annotated, Modifier.weight(1f, fill = false), style = Type.titleLarge,
							// Seul, un titre trop long a la place de passer à la ligne.
							maxLines = if (subtitle.isNullOrEmpty()) 2 else 1, overflow = TextOverflow.Ellipsis, autoSize = TitleAutoSize,
						)
						titleBadge?.invoke()
					}
					if (!subtitle.isNullOrEmpty()) {
						Text(subtitle.annotated, color = scheme.onSurfaceVariant, style = Type.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
				}
			}
		},
		navigationIcon = navigationIcon, actions = allActions, windowInsets = insets, colors = colors,
		expandedHeight = if (isDense) with(LocalDensity.current) { 48.sp.toDp() }.coerceAtLeast(48.dp) else TopAppBarDefaults.TopAppBarExpandedHeight,
	)
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun Loading() {
	Box(Modifier.fillMaxWidth().padding(16.dp), Alignment.Center) { LoadingIndicator() }
}

@Composable
fun Unavailable(title: String, symbol: ImageVector, description: String? = null, action: (@Composable () -> Unit)? = null) {
	Column(Modifier.padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		Symbol(symbol, 48.dp, scheme.onSurfaceVariant)
		Spacer(Modifier.height(16.dp))
		Text(title, style = Type.titleLarge, textAlign = TextAlign.Center)
		if (description != null) {
			Text(description, Modifier.padding(top = 8.dp), scheme.onSurfaceVariant, style = Type.bodyMedium, textAlign = TextAlign.Center)
		}
		if (action != null) {
			Spacer(Modifier.height(24.dp))
			action()
		}
	}
}
