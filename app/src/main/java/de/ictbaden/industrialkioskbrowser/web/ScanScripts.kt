package de.ictbaden.industrialkioskbrowser.web

import de.ictbaden.industrialkioskbrowser.scanner.ScanResult
import org.json.JSONArray
import org.json.JSONObject
import org.json.JSONTokener
import java.net.URLEncoder

/** JavaScript snippets evaluated in the page and helpers for their results. */
object ScanScripts {

    const val SCAN_EVENT = "industrialkioskbrowser:scan"

    /** Collects scanner-related meta tags as a JSON array of `[name, content]` pairs. */
    const val COLLECT_META_TAGS = """(function () {
  var out = [];
  document.querySelectorAll('meta[http-equiv], meta[name]').forEach(function (m) {
    var name = (m.getAttribute('http-equiv') || m.getAttribute('name') || '').toLowerCase();
    if (name === 'scanner' || name === 'scannernavigate' || name === 'scannerterminator') {
      out.push([name, m.getAttribute('content') || '']);
    }
  });
  return JSON.stringify(out);
})()"""

    /**
     * `true` once the document has run its `DOMContentLoaded` handlers. Earlier than `onPageFinished`,
     * which also waits for every image and slow sub-resource.
     */
    const val DOCUMENT_READY = """(function () {
  if (document.readyState === 'complete') return true;
  var nav = performance.getEntriesByType ? performance.getEntriesByType('navigation')[0] : null;
  return !!(nav && nav.domContentLoadedEventEnd > 0);
})()"""

    fun scanPayload(scan: ScanResult): JSONObject = JSONObject().apply {
        put("data", scan.data)
        put("symbology", scan.symbology ?: JSONObject.NULL)
        put("source", scan.source)
        put("timestamp", scan.timestamp)
    }

    /**
     * Dispatches the cancelable `industrialkioskbrowser:scan` event on `window`. Unless a listener calls
     * `preventDefault()`, the data is inserted into the focused text field the way a keyboard wedge
     * would. Evaluates to `"handled"`, `"inserted"`, `"event"`, `"nofield"` or `"pending"`, followed by
     * `" busy"` when the page called `scanner.busy()` while handling it and not yet `ready()`
     * ([parseDelivery]).
     *
     * - [dispatch] false: the event went out on an earlier try on this page, only insert.
     * - [markInsert]: remember the field and the inserted text (a terminator key follows). As long as
     *   that field still has the focus and its value still ends with that text – the page has not
     *   emptied it after the terminator yet – the next delivery returns `"pending"` before doing
     *   anything, also before the event. A field whose whole text is selected counts as free (the scan
     *   replaces it). A new page starts without a mark.
     *
     * Number and email fields do not tell their selection (`selectionStart` is `null`): there the scan
     * replaces the content when all of it is selected and is appended otherwise. Not with
     * `execCommand('insertText')`: like a keyboard it leaves out what a number field does not take, so the
     * label `LOC-12` would become the quantity -12. Set as the value, such a scan empties the field.
     */
    fun deliver(scan: ScanResult, injectIntoFocusedField: Boolean, dispatch: Boolean = true, markInsert: Boolean = false): String =
        """(function (scan, inject, dispatch, mark) {
  var busyBefore = window.$BUSY_FLAG || 0;
  var textTypes = /^(text|search|url|tel|email|password|number)?$/i;
  function focused() {
    var el = document.activeElement;
    for (;;) {
      if (el && el.shadowRoot && el.shadowRoot.activeElement) { el = el.shadowRoot.activeElement; continue; }
      if (el && el.tagName === 'IFRAME') {
        try { el = el.contentDocument.activeElement; continue; } catch (e) { return null; }
      }
      return el;
    }
  }
  function isTextField(el) {
    return !!el && (el.tagName === 'TEXTAREA' || (el.tagName === 'INPUT' && textTypes.test(el.getAttribute('type') || '')));
  }
  // For fields without selectionStart. A number field shows 12.5 as 12,5 in German, the length is the same.
  function allSelected(el) {
    var text = String(el.ownerDocument.defaultView.getSelection());
    return text !== '' && (text === el.value || (el.type === 'number' && text.length === el.value.length));
  }
  var result = (function () {
  var last = window.$LAST_INSERT;
  if (last) {
    var cur = focused();
    if (cur === last.el && isTextField(cur) && last.text && cur.value.slice(-last.text.length) === last.text) {
      var whole = false;
      try { whole = cur.selectionStart === null ? allSelected(cur) : cur.selectionStart === 0 && cur.selectionEnd === cur.value.length; } catch (e) {}
      if (!whole) return 'pending';
    }
    window.$LAST_INSERT = null;
  }
  if (dispatch) {
    var event = new CustomEvent('$SCAN_EVENT', { detail: scan, cancelable: true });
    if (!window.dispatchEvent(event)) return 'handled';
  }
  if (!inject) return 'event';
  var el = focused();
  if (!el) return 'nofield';
  var view = el.ownerDocument.defaultView;
  if (isTextField(el)) {
    if (el.readOnly || el.disabled) return 'nofield';
    var proto = el.tagName === 'TEXTAREA' ? view.HTMLTextAreaElement.prototype : view.HTMLInputElement.prototype;
    var setter = Object.getOwnPropertyDescriptor(proto, 'value').set;
    var start = null, end = null;
    try { start = el.selectionStart; end = el.selectionEnd; } catch (e) {}
    var value = el.value;
    var next = start === null ? (allSelected(el) ? '' : value) + scan.data : value.slice(0, start) + scan.data + value.slice(end);
    setter.call(el, next);
    if (start !== null) { try { el.setSelectionRange(start + scan.data.length, start + scan.data.length); } catch (e) {} }
    el.dispatchEvent(new view.Event('input', { bubbles: true }));
    el.dispatchEvent(new view.Event('change', { bubbles: true }));
    window.$LAST_INSERT = mark ? { el: el, text: scan.data } : null;
    return 'inserted';
  }
  if (el.isContentEditable) {
    el.ownerDocument.execCommand('insertText', false, scan.data);
    return 'inserted';
  }
  return 'nofield';
  })();
  var busyAfter = window.$BUSY_FLAG || 0;
  return busyAfter && busyAfter !== busyBefore ? result + ' busy' : result;
})(${scanPayload(scan)}, $injectIntoFocusedField, $dispatch, $markInsert)"""

    /** Field and text of the last scan inserted with a terminator, for `scanner.queue.waitForFieldClear`. */
    const val LAST_INSERT = "__industrialKioskBrowserLastInsert"

    /** Set by `assets/js/bridge.js`: number of the last `scanner.busy()` call, 0 after `scanner.ready()`. */
    const val BUSY_FLAG = "__industrialKioskBrowserBusy"

    /** Result of [deliver]: the outcome word and whether the page reported itself busy. */
    data class Delivery(val result: String?, val busy: Boolean)

    fun parseDelivery(value: String?): Delivery {
        val text = decodeStringResult(value) ?: return Delivery(null, false)
        val parts = text.split(' ')
        return Delivery(parts.first(), parts.drop(1).contains("busy"))
    }

    /** Fills `%s` in a ScannerNavigate template: JS string literal for `javascript:`, URL-encoded otherwise. */
    fun applyTemplate(template: String, data: String): String =
        if (template.trimStart().startsWith("javascript:", ignoreCase = true)) {
            template.replace("%s", JSONObject.quote(data))
        } else {
            template.replace("%s", URLEncoder.encode(data, "UTF-8"))
        }

    /** What a filled ScannerNavigate template asks for. */
    sealed interface Target {
        data class Script(val js: String) : Target
        data class Address(val url: String) : Target
    }

    /**
     * Fills a ScannerNavigate template. Leading spaces in the meta tag are ignored, so
     * `" javascript:…"` still runs as script; relative targets (`/item?code=%s`) are resolved
     * against [currentUrl].
     */
    fun navigationTarget(template: String, data: String, currentUrl: String?): Target {
        val filled = applyTemplate(template.trim(), data)
        if (filled.startsWith("javascript:", ignoreCase = true)) return Target.Script(filled.substringAfter(':'))
        return Target.Address(resolve(filled, currentUrl))
    }

    /**
     * [target] as a link on the page [currentUrl]. Not with `java.net.URI`: it refuses characters Chromium leaves
     * in an address (`|`, `^`, `{`, `[`), so a filter in the query of the current page (`?f=a|b`) was enough to
     * break every relative target. The WebView resolves `../` itself.
     */
    private fun resolve(target: String, currentUrl: String?): String {
        if (SCHEME.containsMatchIn(target)) return target
        val page = PAGE.find(currentUrl.orEmpty()) ?: return target
        val (origin, path, query) = page.destructured
        return when {
            target.startsWith("//") -> origin.substringBefore("//") + target
            target.startsWith("/") -> origin + target
            target.startsWith("?") -> origin + path + target
            target.startsWith("#") -> origin + path + query + target
            else -> origin + path.substringBeforeLast('/', "") + "/" + target
        }
    }

    private val SCHEME = Regex("^[a-zA-Z][a-zA-Z0-9+.-]*:")

    /** Origin, path and query of an address; the fragment is left out. */
    private val PAGE = Regex("^([a-zA-Z][a-zA-Z0-9+.-]*://[^/?#]*)([^?#]*)(\\?[^#]*)?")

    /** Decodes the value `evaluateJavascript` reports for a script that returns a string. */
    fun decodeStringResult(result: String?): String? {
        if (result == null || result == "null") return null
        return try {
            JSONTokener(result).nextValue() as? String
        } catch (_: Exception) {
            null
        }
    }

    fun parseMetaTags(json: String?): List<Pair<String, String>> {
        val text = decodeStringResult(json) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { index ->
                val pair = array.optJSONArray(index) ?: return@mapNotNull null
                pair.optString(0) to pair.optString(1)
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
