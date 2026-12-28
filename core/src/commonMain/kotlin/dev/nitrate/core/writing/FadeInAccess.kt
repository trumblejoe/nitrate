package dev.nitrate.core.writing

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonPrimitive
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/** Fade In Access, Fade In's own website, shown inside Writing. */
object FadeInAccess {
    const val URL = "https://www.fadeinpro.com/access/"
    private const val SEEN = "function seen(e){return !!e&&e.getClientRects().length>0}"

    /** Google refuses its sign-in in apps' web views: its page is where that shows. */
    fun isGoogleSignIn(url: String): Boolean = host(url) == "accounts.google.com"

    /** Whether [url] is Access itself, the only page Nitrate's keyboard help is for. */
    fun isAccess(url: String): Boolean = url.startsWith(URL)

    /** Goes straight to Access's sign-in page when nobody is signed in; without it, its page about itself comes first. */
    const val SIGN_IN = URL + "?fileMode=open"

    /** The cookie Access keeps for thirty days while someone is signed in; only whether it's there matters. */
    fun signedIn(cookies: String?): Boolean = cookies.orEmpty().split(';').any { it.trim().startsWith("fi-sid=") && it.trim().length > "fi-sid=".length }

    /** The address of the script open at [url], to open it again; null when it's the list of files or anything else. */
    fun script(url: String): String? {
        val address = url.substringBefore('#')
        val asked = address.takeIf { it.startsWith("$URL?") }?.substringAfter('?')?.split('&') ?: return null
        return address.takeIf { "content=editor" in asked && asked.any { (it.startsWith("f=") && it.length > 2) || (it.startsWith("sh=") && it.length > 3) } }
    }

    /** Where to begin: the script last open there, else the list of files, or signing in. */
    fun start(signedIn: Boolean, last: String?): String = if (!signedIn) SIGN_IN else last?.let(::script) ?: URL

    /** Access's own sign-in page, the only one a kept sign-in is ever filled in on. */
    fun isSignIn(url: String): Boolean = url.startsWith(URL + "signin")

    /**
     * Saves the open script with the page's own Ctrl+S, if it says there's something unsaved (as it would tell a
     * browser closing it): its Save writes to Fade In every time, changed or not. Answers 1 when it saved.
     */
    const val SAVE = "(function(){" + SEEN +
        "var p=document.querySelector('.ProseMirror');if(!seen(p))return 0;" +
        "if(window.dispatchEvent(new Event('beforeunload',{cancelable:true})))return 0;" +
        "p.focus();p.dispatchEvent(new KeyboardEvent('keydown',{key:'s',code:'KeyS',ctrlKey:true,bubbles:true,cancelable:true}));return 1})()"

    /** Which script an address opens: "f=…" for one of the user's files, "sh=…" for a shared one; null when none is open. */
    fun key(url: String): String? = script(url)?.substringAfter('?')?.split('&')?.firstOrNull { it.startsWith("f=") || it.startsWith("sh=") }

    /** The address [key] opens at. */
    fun address(key: String): String = "$URL?content=editor&$key"

    /** Whether the open script still has something [SAVE] hasn't finished sending: 1 while it does. */
    const val UNSAVED = "(function(){" + SEEN +
        "return seen(document.querySelector('.ProseMirror'))&&!window.dispatchEvent(new Event('beforeunload',{cancelable:true}))?1:0})()"

    /** Where fetching a script from the list of files is, as [fetchStep] answers. */
    sealed interface FetchStep {
        data object Wait : FetchStep
        data object SignedOut : FetchStep
        /** Not among the user's own files: deleted there, or shared by someone else (Access downloads only the user's own). */
        data object Missing : FetchStep
        /** As it was when [stamp][Pressed.stamp] was last seen: nothing to download. */
        data object Same : FetchStep
        /** Its Download was pressed: the file comes as a download. */
        data class Pressed(val name: String, val stamp: String) : FetchStep
    }

    /** The list of files as the page holds it (tree, and here: the folder it's showing), or an answer that it isn't there. */
    private const val LIST =
        "if(location.origin!=='https://www.fadeinpro.com'||location.pathname.indexOf('/access/')!==0)return ['WAIT'];" +
        "if(location.pathname.indexOf('/access/signin')===0)return ['SIGNED_OUT'];" +
        "var rows=[].slice.call(document.querySelectorAll('.tree-node[data-nodeid]'));if(!rows.length)return ['WAIT'];" +
        "var f=rows[0][Object.keys(rows[0]).filter(function(k){return k.indexOf('__reactFiber$')===0})[0]],tree=null,here=0;" +
        "while(f&&!tree){var p=f.memoizedProps;if(p&&Array.isArray(p.tree)){tree=p.tree;here=p.rootId}f=f.return}if(!tree)return ['WAIT'];" +
        "function node(i){return tree.filter(function(n){return n.id===i})[0]}" +
        "function row(n){return rows.filter(function(r){return r.getAttribute('data-nodeid')===String(n.id)})[0]}"

    /** Where sending a script to the list of files is, as [sendStep] answers. */
    sealed interface SendStep {
        data object Wait : SendStep
        data object SignedOut : SendStep
        data object Missing : SendStep
        /** Changed there since it was fetched: nothing was sent. */
        data object Changed : SendStep
        /** Locked there, or being written by several people at once. */
        data object Locked : SendStep
        /** Nothing in the way: [dropFile] hands the page the file, called [name]. */
        data class Ready(val name: String) : SendStep
        /** Fade In has it, as [key]. */
        data class Sent(val key: String, val name: String, val stamp: String) : SendStep
        /** Fade In refused it, in its own words. */
        data class Refused(val why: String) : SendStep
    }

    /**
     * One step of putting a file in Access's list: over its script [key] as [known] says it still is (Fade In keeps
     * the one before as a version), or as a new one called [name] with no [key]. It opens the folder the script is
     * in, answers READY once, and after [dropFile] agrees to Fade In's own "Replace existing…" question.
     */
    fun sendStep(key: String?, known: String?, name: String): String = "(function(K,S,N){" + LIST +
        "function seen(e){return !!e&&e.getClientRects().length>0}" +
        "var sent=window.__nitrateSent,n=K&&tree.filter(function(n){return n.isFile&&n.data&&String(n.data.fid)===K})[0];" +
        "function stamp(n){return [n.data.modified,n.data.size,n.data.current].join('.')}" +
        "if(K){var up=n;while(up&&up.parent>0)up=node(up.parent);if(!n||!up||up.parent!==0)return ['MISSING']}" +
        "if(sent){if(!K)n=tree.filter(function(n){return n.isFile&&n.parent===0&&n.data&&n.data.name===sent&&n.data.fid})[0];" +
        "if(n&&(!K||stamp(n)!==S))return ['SENT','f='+n.data.fid,String(n.text||''),stamp(n)];" +
        "var d=[].filter.call(document.querySelectorAll('.MuiDialog-root'),seen)[0];if(!d)return ['WAIT'];" +
        "var ok=[].filter.call(d.querySelectorAll('button'),function(b){return b.textContent.trim()==='Replace'})[0];" +
        "if(ok&&K&&d.textContent.indexOf(\"'\"+sent+\"'\")>=0){if(!window.__nitrateAgreed){window.__nitrateAgreed=1;ok.click()}return ['WAIT']}" +
        "if(window.__nitrateAgreed&&ok)return ['WAIT'];" +
        "var said=d.querySelector('.MuiDialogContent-root')||d;return ['REFUSED',said.textContent.trim().slice(0,200)]}" +
        "if(K){if(n.data.shid||n.data.flags&16)return ['LOCKED'];if(stamp(n)!==S)return ['CHANGED'];" +
        "if(tree.filter(function(m){return m.parent===n.parent&&m.data&&m.data.name===n.data.name})[0]!==n)return ['LOCKED'];" +
        "if(here!==n.parent){for(up=node(n.parent);up;up=node(up.parent)){var r=row(up);" +
        "if(r){r.click();if(r.querySelector('.expandIconWrapper'))r.click();break}}return ['WAIT']}" +
        "return ['READY',n.data.name]}" +
        "if(here!==0)return ['WAIT'];function free(t){return !tree.some(function(m){return m.parent===0&&m.data&&m.data.name===t+'.fadein'})}" +
        "var t=N,i=2;while(!free(t))t=N+' '+i++;return ['READY',t+'.fadein']" +
        "})(" + (key?.substringAfter('=')?.let(::js) ?: "null") + "," + (known?.let(::js) ?: "null") + "," + js(name) + ")"

    /** Drops [file] on the list of files, as a file dragged there from the desktop, for its own Upload to take. */
    @OptIn(ExperimentalEncodingApi::class)
    fun dropFile(name: String, file: ByteArray): String = "(function(N,B){" +
        "if(location.origin!=='https://www.fadeinpro.com'||window.__nitrateSent)return 0;" +
        "var to=document.getElementById('filebrowser');if(!to)return 0;" +
        "var s=atob(B),a=new Uint8Array(s.length);for(var i=0;i<s.length;i++)a[i]=s.charCodeAt(i);" +
        "var d=new DataTransfer();d.items.add(new File([a],N,{type:'application/octet-stream'}));window.__nitrateSent=N;" +
        "to.dispatchEvent(new DragEvent('drop',{bubbles:true,cancelable:true,dataTransfer:d}));return 1" +
        "})(" + js(name) + ",\"" + Base64.Default.encode(file) + "\")"

    /** What a script called [title] is called as a new file there: Fade In refuses some characters in names. */
    fun fileName(title: String): String =
        title.map { if (it in "/\\:*?\"<>|" || it < ' ') ' ' else it }.joinToString("").replace(Regex(" +"), " ").trim().trimStart('.').trim().take(80).trim().ifEmpty { "Untitled" } // English on purpose: a file name

    fun sendStepOf(answer: String?): SendStep {
        val parts = answered(answer)
        return when (parts?.firstOrNull()) {
            "SIGNED_OUT" -> SendStep.SignedOut
            "MISSING" -> SendStep.Missing
            "CHANGED" -> SendStep.Changed
            "LOCKED" -> SendStep.Locked
            "READY" -> if (parts.size == 2) SendStep.Ready(parts[1]) else SendStep.Wait
            "SENT" -> if (parts.size == 4) SendStep.Sent(parts[1], parts[2], parts[3]) else SendStep.Wait
            "REFUSED" -> SendStep.Refused(parts.getOrNull(1).orEmpty())
            else -> SendStep.Wait
        }
    }

    private fun answered(answer: String?): List<String>? = runCatching { Json.parseToJsonElement(answer.orEmpty()).jsonArray.map { it.jsonPrimitive.content } }.getOrNull()

    /**
     * One step of downloading [key] in Access's list of files, by its own menus: opens the folders it's in, then its
     * menu, then presses Download. It finds the script among what the page already lists (names may repeat), sends
     * nothing itself, and stops short of downloading when the file is as [known] says.
     */
    fun fetchStep(key: String, known: String?): String = "(function(K,S){" + LIST +
        "var at=K.indexOf('='),kind=K.slice(0,at)==='sh'?'shid':'fid',id=K.slice(at+1);" +
        "var n=tree.filter(function(n){return n.isFile&&n.data&&String(n.data[kind])===id})[0],up=n;" +
        "while(up&&up.parent>0)up=node(up.parent);if(!n||!up||up.parent!==0)return ['MISSING'];" +
        "var stamp=[n.data.modified,n.data.size,n.data.current].join('.');if(stamp===S)return ['SAME'];" +
        "var r=row(n);if(r){" +
        "var go=[].filter.call(document.querySelectorAll('.MuiMenu-root li,[role=menu] li'),function(l){return l.textContent.trim()==='Download'})[0];" +
        "if(go){go.click();return ['PRESSED',String(n.text||''),stamp]}" +
        "var b=r.getBoundingClientRect();r.dispatchEvent(new MouseEvent('contextmenu',{bubbles:true,cancelable:true,clientX:b.left+5,clientY:b.top+5}));return ['WAIT']}" +
        "for(up=node(n.parent);up;up=node(up.parent)){r=row(up);if(r){(r.querySelector('.expandIconWrapper:not(.isOpen)>div')||r).click();break}}" +
        "return ['WAIT']})(" + js(key) + "," + (known?.let(::js) ?: "null") + ")"

    fun fetchStepOf(answer: String?): FetchStep {
        val parts = answered(answer)
        return when (parts?.firstOrNull()) {
            "SIGNED_OUT" -> FetchStep.SignedOut
            "MISSING" -> FetchStep.Missing
            "SAME" -> FetchStep.Same
            "PRESSED" -> if (parts.size == 3) FetchStep.Pressed(parts[1], parts[2]) else FetchStep.Wait
            else -> FetchStep.Wait
        }
    }

    /** Where the sign-in page is, as [signInStep] answers. */
    enum class SignInStep { WAIT, PASSWORD, SENT, REFUSED, GONE }

    /**
     * One step of signing in with email on [isSignIn]'s page, answering a [SignInStep]. The [password] is given only
     * once the page asked for it (PASSWORD), and the script itself checks where it's running before using either.
     */
    fun signInStep(email: String, password: String?): String = "(function(E,P){" + SEEN +
        "if(location.origin!=='https://www.fadeinpro.com'||location.pathname.indexOf('/access/signin')!==0)return 'GONE';" +
        "function one(s){return [].filter.call(document.querySelectorAll(s),seen)[0]}" +
        "function put(e,v){Object.getOwnPropertyDescriptor(HTMLInputElement.prototype,'value').set.call(e,v);" +
        "['input','change'].forEach(function(n){e.dispatchEvent(new Event(n,{bubbles:true}))})}" +
        "if(one('.firebaseui-error:not(.firebaseui-hidden)')||one('.firebaseui-id-new-password'))return 'REFUSED';" +
        "var p=one('input.firebaseui-id-password'),go=one('.firebaseui-id-submit');" +
        "if(p){if(P===null)return 'PASSWORD';put(p,P);go.click();return 'SENT'}" +
        "var e=one('input.firebaseui-id-email');if(e){if(e.value!==E){put(e,E);go.click()}return 'WAIT'}" +
        "var b=one('[data-provider-id=password]');if(b)b.click();return 'WAIT'})(" + js(email) + "," + (password?.let(::js) ?: "null") + ")"

    fun signInStepOf(answer: String?): SignInStep = SignInStep.entries.firstOrNull { "\"${it.name}\"" == answer } ?: SignInStep.WAIT

    /** [text] as a JavaScript string: everything but plain letters and digits escaped, so nothing in it can end it. */
    private fun js(text: String): String = text.map { c -> if (c in 'a'..'z' || c in 'A'..'Z' || c in '0'..'9') c.toString() else "\\u" + c.code.toString(16).padStart(4, '0') }.joinToString("", "\"", "\"")

    /**
     * Gives the keys to the page's main part (the open script, else the list of files), which answers the arrows and
     * Enter itself; only when nothing has them, as when a page has just opened. Answers 1 when it did. Like
     * [OPEN_MENU], it looks only for these parts of the page, never at what's written in them.
     */
    const val TAKE_KEYS = "(function(){" + SEEN +
        "var a=document.activeElement;if(a&&a!==document.body)return 0;" +
        "var p=document.querySelector('.ProseMirror');if(!seen(p))p=document.getElementById('filetree');" +
        "if(!seen(p))return 0;p.focus();return document.activeElement===p?1:0})()"

    /**
     * Opens the script's menus (File first; arrows, Enter and Escape work from there). In the list of files it
     * answers where the chosen file's own menu button is instead ([place]), else the list's: that menu opens where
     * it's touched, so it has to be a real touch.
     */
    const val OPEN_MENU = "(function(){" + SEEN +
        "if([].some.call(document.querySelectorAll('.MuiDialog-root,.MuiMenu-root'),seen))return 0;" +
        "var b=[].filter.call(document.querySelectorAll('.menubar button'),seen)[0];if(b){b.click();return 1}" +
        "b=document.querySelector('.customNode-selected .context-button');" +
        "if(b)b.scrollIntoView({block:'nearest'});if(!seen(b))b=document.getElementById('navbar-button');if(!seen(b))return 0;" +
        "var r=b.getBoundingClientRect();return [(r.left+r.width/2)/innerWidth,(r.top+r.height/2)/innerHeight]})()"

    /** A place [OPEN_MENU] answered, as parts of the page's width and height; null when it answered anything else. */
    fun place(answer: String?): Pair<Float, Float>? {
        val parts = answer?.trim()?.takeIf { it.startsWith("[") && it.endsWith("]") }?.drop(1)?.dropLast(1)?.split(',')?.mapNotNull { it.trim().toFloatOrNull() }
        return parts?.takeIf { p -> p.size == 2 && p.all { it in 0f..1f } }?.let { it[0] to it[1] }
    }

    /** Access hands a download over as a `data:` address holding the file itself; null for anything else. */
    @OptIn(ExperimentalEncodingApi::class)
    fun download(url: String): ByteArray? {
        if (!url.startsWith("data:", ignoreCase = true)) return null
        val comma = url.indexOf(',')
        if (comma < 0 || !url.substring(0, comma).endsWith(";base64", ignoreCase = true)) return null
        // An address may carry base64's marks escaped.
        val body = url.substring(comma + 1).replace("%2B", "+", true).replace("%2F", "/", true).replace("%3D", "=", true)
        return runCatching { Base64.Default.decode(body) }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun host(url: String): String? =
        url.takeIf { it.startsWith("https://", ignoreCase = true) }?.substring(8)?.takeWhile { it !in "/?#" }?.substringAfterLast('@')?.substringBefore(':')?.lowercase()
}
