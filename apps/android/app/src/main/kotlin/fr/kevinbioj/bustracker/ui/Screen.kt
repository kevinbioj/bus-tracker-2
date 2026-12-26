package fr.kevinbioj.bustracker.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

/** Place à laisser en bas des écrans, sous la barre d'onglets. */
val LocalBottomBarHeight = compositionLocalOf { 0.dp }

/** Fronton posé au-dessus de la barre de navigation, qui en prend la teinte, sombre, et le prolonge. */
class Banner(val color: Color, val content: @Composable () -> Unit)

/**
 * Écran à barre de navigation : boutons vitrés, titre centré, ou grand titre qui défile avec le contenu. Le contenu
 * est une liste, qui passe sous la barre en s'y estompant.
 *
 * Dans une feuille, la barre porte le bouton qui la referme, et la recherche se place en bas, à portée du pouce.
 */
@Composable
fun Screen(
	/** Texte simple ou `AnnotatedString`, comme le sous-titre. */
	title: CharSequence,
	subtitle: CharSequence? = null,
	/** Pastille accolée au titre, à sa droite. */
	titleBadge: (@Composable () -> Unit)? = null,
	/** Sans sous-titre, le titre prend toute la hauteur de la barre : plus gros, ou sur deux lignes s'il est long. */
	isTitleAlone: Boolean = false,
	/** Titre et sous-titre à gauche, à la suite de l'image, plutôt que centrés. */
	isTitleLeading: Boolean = false,
	isLarge: Boolean = false,
	/** Fond gris, pour des blocs arrondis ; une feuille impose le sien. */
	isGrouped: Boolean = false,
	banner: Banner? = null,
	leading: (@Composable () -> Unit)? = null,
	/** Image posée à même la barre, avant le titre. */
	emblem: (@Composable () -> Unit)? = null,
	trailing: (@Composable () -> Unit)? = null,
	search: Search? = null,
	/** Ce qui reste en place sous la barre quand la liste défile. */
	header: (@Composable () -> Unit)? = null,
	footer: (@Composable () -> Unit)? = null,
	/** Message centré, à la place d'un contenu vide. */
	overlay: (@Composable () -> Unit)? = null,
	onRefresh: (suspend () -> Unit)? = null,
	state: LazyListState = rememberLazyListState(),
	content: LazyListScope.() -> Unit,
) {
	val density = LocalDensity.current
	val isInSheet = LocalInSheet.current
	val backdrop = rememberBackdrop()
	val background = if (isGrouped) palette.grouped else palette.background

	var topBarHeight by remember { mutableIntStateOf(0) }
	var headerHeight by remember { mutableIntStateOf(0) }
	val barHeight = topBarHeight + headerHeight
	var footerHeight by remember { mutableIntStateOf(0) }
	val foldedSearch = search?.takeIf { !isInSheet && header != null }
	val bottomInset = maxOf(
		LocalBottomBarHeight.current,
		WindowInsets.ime.asPaddingValues().calculateBottomPadding(),
		WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
	)
	val padding = with(density) {
		PaddingValues(
			top = barHeight.toDp() + if (foldedSearch != null) FoldingSearchHeight else 0.dp,
			bottom = bottomInset + footerHeight.toDp() + 12.dp,
		)
	}

	Box(Modifier.fillMaxSize()) {
		Box(
			Modifier.fillMaxSize().then(
				if (isInSheet) Modifier.fadeTop { if (banner != null) 0f else barHeight.toFloat() }
				else Modifier.backdropSource(backdrop).background(background),
			),
		) {
			Refreshable(onRefresh) {
				LazyColumn(Modifier.fillMaxSize(), state, padding) {
					if (isLarge) {
						item(key = "title") {
							Text(title.annotated, Modifier.padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 8.dp), style = Type.largeTitle)
						}
					}
					if (search != null && !isInSheet && foldedSearch == null) {
						item(key = "search") { SearchField(search, Modifier.padding(horizontal = 16.dp).padding(bottom = 10.dp)) }
					}
					content()
				}
			}
			if (overlay != null) Box(Modifier.fillMaxSize().padding(padding), Alignment.Center) { overlay() }
		}

		CompositionLocalProvider(LocalBackdrop provides backdrop.takeUnless { isInSheet }) {
			val isScrolled = state.firstVisibleItemIndex > 0 || state.firstVisibleItemScrollOffset > 0
			Box(Modifier.fillMaxWidth()) {
				val veil = when {
					isInSheet || !isScrolled -> Modifier
					header != null -> Modifier.blurred(backdrop, 20.dp, background.copy(alpha = 0.7f))
					else -> Modifier.blurFade(backdrop, background.copy(alpha = 0.75f), solid = 0.7f)
				}
				Box(Modifier.matchParentSize().then(veil))
				Column {
					Box(Modifier.onSizeChanged { topBarHeight = it.height }) {
						TopBar(title.takeUnless { isLarge && state.firstVisibleItemIndex == 0 }, isTitleAlone, isTitleLeading, subtitle, titleBadge, banner, leading, emblem, trailing)
					}
					// Au-dessus d'un en-tête fixe, la recherche se replie à mesure que la liste défile.
					if (foldedSearch != null) FoldingSearch(foldedSearch, state)
					Box(Modifier.onSizeChanged { headerHeight = it.height }) { header?.invoke() }
				}
				if (header != null && isScrolled) Separator(Modifier.align(Alignment.BottomCenter))
			}

			Column(
				Modifier.align(Alignment.BottomCenter).padding(bottom = bottomInset).fillMaxWidth().onSizeChanged { footerHeight = it.height },
			) {
				footer?.invoke()
				if (search != null && isInSheet) SearchField(search, Modifier.padding(horizontal = 28.dp, vertical = 10.dp), isGlass = true)
			}
		}
	}
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Refreshable(onRefresh: (suspend () -> Unit)?, content: @Composable () -> Unit) {
	if (onRefresh == null) {
		content()
		return
	}
	val scope = rememberCoroutineScope()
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
	PullToRefreshBox(isRefreshing, refresh) { content() }
}

private val FoldingSearchHeight = SearchFieldHeight + 10.dp

@Composable
private fun FoldingSearch(search: Search, state: LazyListState) {
	val scrolled = with(LocalDensity.current) { state.firstVisibleItemScrollOffset.toDp() }
	val visible = if (state.firstVisibleItemIndex > 0) 0.dp else (FoldingSearchHeight - scrolled).coerceAtLeast(0.dp)
	if (visible == 0.dp) return
	Box(Modifier.fillMaxWidth().height(visible).clipToBounds().alpha(visible / FoldingSearchHeight)) {
		SearchField(search, Modifier.padding(horizontal = 16.dp).padding(top = 2.dp))
	}
}

private val CharSequence.annotated: AnnotatedString get() = this as? AnnotatedString ?: AnnotatedString(toString())

@Composable
private fun TopBar(
	title: CharSequence?,
	isTitleAlone: Boolean,
	isTitleLeading: Boolean,
	subtitle: CharSequence?,
	titleBadge: (@Composable () -> Unit)?,
	banner: Banner?,
	leading: (@Composable () -> Unit)?,
	emblem: (@Composable () -> Unit)?,
	trailing: (@Composable () -> Unit)?,
) {
	if (banner == null) {
		// Sous la barre d'état dans un onglet, sous la poignée dans une feuille.
		val top = if (LocalInSheet.current) 14.dp else WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
		Bar(title, isTitleAlone, isTitleLeading, subtitle, titleBadge, leading, emblem, trailing, Modifier.padding(top = top))
	} else {
		DarkTheme {
			Column(Modifier.background(banner.color)) {
				Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 20.dp, bottom = 10.dp)) { banner.content() }
				Bar(title, isTitleAlone, isTitleLeading, subtitle, titleBadge, leading, emblem, trailing, Modifier)
			}
		}
	}
}

@Composable
private fun Bar(
	title: CharSequence?,
	isTitleAlone: Boolean,
	isTitleLeading: Boolean,
	subtitle: CharSequence?,
	titleBadge: (@Composable () -> Unit)?,
	leading: (@Composable () -> Unit)?,
	emblem: (@Composable () -> Unit)?,
	trailing: (@Composable () -> Unit)?,
	modifier: Modifier,
) {
	Layout(
		contents = listOf(
			{
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					LocalBack.current?.let { back -> BarGroup { BarButton("Retour", Symbols.back, onClick = back) } }
					if (leading != null) BarGroup { leading() }
					emblem?.invoke()
				}
			},
			{
				Column(horizontalAlignment = if (isTitleLeading) Alignment.Start else Alignment.CenterHorizontally) {
					if (title == null) return@Column
					Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
						if (isTitleAlone) LoneTitle(title.annotated, if (isTitleLeading) TextAlign.Start else TextAlign.Center, Modifier.weight(1f, fill = false))
						else Text(
							title.annotated, Modifier.weight(1f, fill = false), style = Type.headline,
							maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
							// Une pastille dépliée ne doit pas couper le numéro d'un véhicule.
							autoSize = if (titleBadge == null) null else HeadlineAutoSize,
						)
						titleBadge?.invoke()
					}
					if (!subtitle.isNullOrEmpty()) {
						Text(subtitle.annotated, color = palette.secondary, style = Type.caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
					}
				}
			},
			{
				Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
					if (trailing != null) BarGroup { trailing() }
					LocalDismiss.current?.let { dismiss -> BarGroup { BarButton("Fermer", Symbols.close, onClick = dismiss) } }
				}
			},
		),
		modifier = modifier.fillMaxWidth().height(54.dp).padding(horizontal = 16.dp),
	) { (start, center, end), constraints ->
		val loose = constraints.copy(minWidth = 0, minHeight = 0)
		val left = start.first().measure(loose)
		val right = end.first().measure(loose)
		val gap = 12.dp.roundToPx()
		val free = (constraints.maxWidth - left.width - right.width - 2 * gap).coerceAtLeast(0)
		val middle = center.first().measure(loose.copy(maxWidth = free))
		layout(constraints.maxWidth, constraints.maxHeight) {
			fun y(height: Int) = (constraints.maxHeight - height) / 2
			left.place(0, y(left.height))
			right.place(constraints.maxWidth - right.width, y(right.height))
			// Centré sur l'écran, sauf si les boutons l'en empêchent.
			val centered = if (isTitleLeading) 0 else (constraints.maxWidth - middle.width) / 2
			val latest = constraints.maxWidth - right.width - gap - middle.width
			middle.place(centered.coerceAtMost(latest).coerceAtLeast(left.width + gap), y(middle.height))
		}
	}
}

private val HeadlineAutoSize = TextAutoSize.StepBased(Type.headline.fontSize * 0.7f, Type.headline.fontSize, 0.5.sp)

@Composable
private fun LoneTitle(title: AnnotatedString, textAlign: TextAlign, modifier: Modifier) {
	val measurer = rememberTextMeasurer()
	BoxWithConstraints(modifier) {
		val style = listOf(Type.title2, Type.title3.bold).firstOrNull {
			measurer.measure(title, it, softWrap = false, maxLines = 1).size.width <= constraints.maxWidth
		}
		if (style != null) Text(title, style = style, maxLines = 1)
		else Text(
			title, style = Type.headline.copy(lineBreak = LineBreak.Heading), maxLines = 2, overflow = TextOverflow.Ellipsis,
			textAlign = textAlign, autoSize = HeadlineAutoSize,
		)
	}
}

@Composable
private fun BarGroup(content: @Composable () -> Unit) {
	Row(
		Modifier.height(44.dp).glass(CircleShape, elevation = 3.dp),
		verticalAlignment = Alignment.CenterVertically,
	) { content() }
}

@Composable
fun Loading() {
	Box(Modifier.fillMaxWidth().padding(20.dp), Alignment.Center) {
		CircularProgressIndicator(Modifier.height(24.dp).widthIn(max = 24.dp), color = palette.secondary, strokeWidth = 2.5.dp)
	}
}

@Composable
fun Unavailable(title: String, symbol: ImageVector, description: String? = null, action: (@Composable () -> Unit)? = null) {
	Column(Modifier.padding(horizontal = 40.dp), horizontalAlignment = Alignment.CenterHorizontally) {
		Symbol(symbol, 56.dp, palette.secondary)
		Spacer(Modifier.height(12.dp))
		Text(title, style = Type.title2, textAlign = TextAlign.Center)
		if (description != null) {
			Text(description, Modifier.padding(top = 4.dp), palette.secondary, style = Type.subheadline, textAlign = TextAlign.Center)
		}
		if (action != null) {
			Spacer(Modifier.height(16.dp))
			action()
		}
	}
}
