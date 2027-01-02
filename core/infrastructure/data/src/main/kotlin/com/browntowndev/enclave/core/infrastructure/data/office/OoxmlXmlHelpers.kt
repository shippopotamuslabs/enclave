package com.browntowndev.enclave.core.infrastructure.data.office

import org.w3c.dom.Element
import org.w3c.dom.Node

/** Returns all direct child elements of [node], optionally filtered by XML [localName]. */
internal fun childElements(
    node: Node,
    localName: String? = null,
): List<Element> {
    val result = mutableListOf<Element>()
    val children = node.childNodes
    for (index in 0 until children.length) {
        val child = children.item(index)
        if (child is Element && (localName == null || child.xmlLocalName() == localName)) {
            result += child
        }
    }
    return result
}

/** Returns the first direct child element matching [localName], or null. */
internal fun firstChildElement(
    node: Node,
    localName: String,
): Element? {
    val children = node.childNodes
    for (index in 0 until children.length) {
        val child = children.item(index)
        if (child is Element && child.xmlLocalName() == localName) return child
    }
    return null
}

/** Returns the local name of an element regardless of namespace prefix. */
internal fun Element.xmlLocalName(): String = localName ?: tagName.substringAfter(':')

/** Returns the value of the first attribute matching [localName] regardless of namespace prefix. */
internal fun Element.attrValue(localName: String): String? {
    val attrs = attributes ?: return null
    for (index in 0 until attrs.length) {
        val attr = attrs.item(index)
        val name = attr.localName ?: attr.nodeName.substringAfter(':')
        if (name == localName) return attr.nodeValue
    }
    return null
}

/**
 * Returns the OOXML relationship id (`r:id` or `r:embed`) without colliding
 * with unqualified attributes such as `<p:sldId id="256" r:id="rId2"/>`.
 */
internal fun Element.relationshipIdAttr(localName: String = "id"): String? {
    getAttributeNS(OOXML_REL_NS, localName)?.takeIf { it.isNotEmpty() }?.let { return it }
    getAttribute("r:$localName")?.takeIf { it.isNotEmpty() }?.let { return it }
    return attrValue(localName)
}

private const val OOXML_REL_NS: String = "http://schemas.openxmlformats.org/officeDocument/2006/relationships"

/** Returns the concatenated text content of all direct child `<t>` elements matching [localName]. */
internal fun collectText(
    node: Node,
    localName: String = "t",
): String {
    val out = StringBuilder()
    val children = node.childNodes
    for (index in 0 until children.length) {
        val child = children.item(index)
        if (child is Element && child.xmlLocalName() == localName) {
            out.append(child.textContent ?: "")
        }
    }
    return out.toString()
}

/** Recursively searches descendants for the first element matching [localName]. */
internal fun findFirstDescendant(
    node: Node,
    localName: String,
): Element? {
    val children = node.childNodes
    for (index in 0 until children.length) {
        val child = children.item(index)
        if (child is Element) {
            if (child.xmlLocalName() == localName) return child
            findFirstDescendant(child, localName)?.let { return it }
        }
    }
    return null
}

/** Parses an OOXML boolean toggle element (`w:b`, `w:i`, `w:u`, `w:strike`); `val="0"` or `"false"` disables it. */
internal fun isToggleEnabled(element: Element): Boolean {
    val raw = element.attrValue("val")?.lowercase() ?: return true
    return raw != "0" && raw != "false" && raw != "none"
}

/** Resolves an internal-only relationship [relId] against [baseDir], rejecting external or escaping targets. */
internal fun resolveInternalRelationshipTarget(
    rels: Map<String, OoxmlRelationship>,
    relId: String,
    baseDir: String,
): String? {
    val rel = rels[relId] ?: return null
    if (rel.isExternal) return null
    return resolveZipTarget(baseDir, rel.target)
}
