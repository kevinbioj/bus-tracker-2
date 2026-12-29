package fr.kevinbioj.bustracker.support

import fr.kevinbioj.bustracker.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.rules.ExternalResource
import org.w3c.dom.Element

class InterfaceLanguage(private val folder: String = "values") : ExternalResource() {
	private val names = listOf(R.string::class.java, R.plurals::class.java)
		.flatMap { it.fields.toList() }.associate { it.getInt(null) to it.name }

	override fun before() {
		val resources = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File("src/main/res/$folder/strings.xml"))
		fun elements(tag: String) = resources.getElementsByTagName(tag).let { nodes -> List(nodes.length) { nodes.item(it) as Element } }
		fun content(element: Element) = element.textContent.replace("\\'", "'")
		val texts = elements("string").associate { it.getAttribute("name") to content(it) }
		val plurals = elements("item").associate { ((it.parentNode as Element).getAttribute("name") to it.getAttribute("quantity")) to content(it) }
		Strings.text = { texts.getValue(names.getValue(it)) }
		Strings.quantityText = { id, count -> plurals.getValue(names.getValue(id) to if (count == 1) "one" else "other") }
	}
}
