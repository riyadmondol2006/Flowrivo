package com.riyadm.flowrivo.core

/**
 * Functions a script can call by name, such as `setWifi(true)` or `say("hello")`. Imported scripts expect these names, and
 * each one simply runs one of our own actions. A test checks every action and field named here against the real ones.
 */
object ScriptLibrary {
    /** [args] maps the action's fields to JavaScript expressions over [params]. [gives] names the result to hand back instead of true or false. */
    class Fn(val name: String, val params: String, val action: String, val args: Map<String, String> = emptyMap(), val gives: String = "")

    val functions: List<Fn> = buildList {
        fun fn(name: String, params: String, action: String, vararg args: Pair<String, String>, gives: String = "") { add(Fn(name, params, action, args.toMap(), gives)) }
        fun switch(name: String, action: String) = fn(name, "on", action, "set" to "__on(on)")
        // Sound
        for ((n, a) in listOf("alarmVol" to "alarm", "btVoiceVol" to "bt", "callVol" to "call", "dtmfVol" to "dtmf", "mediaVol" to "media", "notificationVol" to "notify", "ringerVol" to "ring", "systemVol" to "system")) fn(n, "level,display,sound", "vol.$a", "level" to "level", "show" to "!!display", "sound" to "!!sound")
        switch("micMute", "snd.mic"); switch("soundEffects", "snd.touch"); switch("haptics", "snd.haptic"); switch("pulse", "snd.pulse"); switch("speakerphone", "snd.speaker"); switch("speakerPhone", "snd.speaker")
        fn("silentMode", "mode", "snd.mode", "mode" to "({off:'sound',vibrate:'vibrate',on:'silent'})[mode]||mode")
        fn("audioRecord", "path,source,codec,format", "media.record", "file" to "path", "codec" to "/^amr/.test(codec)?'amr':'aac'"); fn("audioRecordStop", "", "media.record_stop")
        fn("musicPlay", "path,offset,loop,stream", "media.play", "file" to "path", "start" to "offset||0", "loop" to "!!loop", "stream" to "stream||'media'", "async" to "true"); fn("musicStop", "", "media.stop"); fn("musicSkip", "seconds", "media.skip", "sec" to "seconds"); fn("musicBack", "seconds", "media.back", "sec" to "seconds")
        fn("mediaControl", "what", "media.control", "do" to "({next:'next',pause:'pause',prev:'previous',toggle:'toggle',stop:'stop',play:'play'})[what]||what")
        fn("say", "text,engine,voice,stream,pitch,speed", "alert.say", "text" to "text", "voice" to "voice", "stream" to "stream||'media'", "pitch" to "pitch==null?5:pitch", "speed" to "speed==null?5:speed", "async" to "false")
        // Network
        switch("setWifi", "net.wifi"); switch("setBT", "net.bluetooth"); switch("mobileData", "net.mobile"); switch("setAirplaneMode", "net.airplane"); switch("setAutoSync", "net.sync"); switch("wifiTether", "net.hotspot"); switch("usbTether", "net.usb_tether")
        fn("setBTID", "name", "net.bt_name", "name" to "name"); fn("browseURL", "url", "net.browse", "url" to "url")
        // Phone
        fn("call", "number,dial", "phone.call", "to" to "number", "auto" to "!!dial"); fn("endCall", "", "phone.end"); fn("takeCall", "", "phone.answer"); fn("sendSMS", "number,text", "phone.sms", "to" to "number", "text" to "text")
        fn("composeSMS", "to,message", "phone.sms_draft", "to" to "to", "text" to "message"); fn("composeMMS", "to,subject,message,path", "phone.mms_draft", "to" to "to", "subject" to "subject", "text" to "message", "file" to "path"); fn("composeEmail", "to,subject,message", "net.mail", "to" to "to", "subject" to "subject", "text" to "message")
        // Display
        switch("displayAutoBright", "disp.auto"); switch("displayAutoRotate", "disp.rotate"); switch("displayRotate", "disp.rotate"); switch("carMode", "disp.car")
        fn("displayTimeout", "hours,minutes,seconds", "disp.timeout", "h" to "hours||0", "m" to "minutes||0", "s" to "seconds||0"); fn("nightMode", "on", "disp.dark", "mode" to "on?'yes':'no'"); fn("setWallpaper", "path", "disp.wallpaper", "image" to "path"); fn("statusBar", "expanded", "disp.shade", "set" to "expanded?'open':'close'")
        fn("stayOn", "mode", "disp.awake", "mode" to "({never:'0',ac:'1',usb:'2',any:'7'})[mode]||mode"); fn("systemLock", "", "disp.off")
        // Files. Paths without a slash in front start in shared storage, as they always did.
        fn("createDir", "path,parents,root", "file.mkdir", "folder" to "path", "parents" to "!!parents", "root" to "!!root"); fn("deleteDir", "path,recurse,root", "file.delete_folder", "folder" to "path", "all" to "!!recurse", "root" to "!!root"); fn("deleteFile", "path,shred,root", "file.delete", "file" to "path", "root" to "!!root")
        fn("listFiles", "path,hidden", "file.list", "folder" to "path", "hidden" to "!!hidden", "var" to "'found'", gives = "found"); fn("zip", "path,level,remove", "file.zip", "file" to "path", "level" to "level||6", "delete" to "!!remove"); fn("unzip", "path,remove", "file.unzip", "file" to "path", "delete" to "!!remove"); fn("scanCard", "path", "media.scan", "file" to "path")
        fn("encryptFile", "path,key,keep,shred", "crypt.file", "file" to "path", "name" to "key||'default'", "delete" to "!!shred"); fn("decryptFile", "path,key", "crypt.file_open", "file" to "path", "name" to "key||'default'"); fn("encryptDir", "path,key,keep,shred", "crypt.folder", "file" to "path", "name" to "key||'default'", "delete" to "!!shred"); fn("decryptDir", "path,key", "crypt.folder_open", "file" to "path", "name" to "key||'default'")
        fn("setKey", "key,passphrase", "crypt.key_set", "name" to "key", "password" to "passphrase"); fn("clearKey", "key", "crypt.key_clear", "name" to "key"); fn("enterKey", "title,key", "crypt.key_ask", "name" to "key||'default'", "title" to "title||'Enter password'")
        // Pictures
        fn("loadImage", "path", "img.load", "image" to "path"); fn("saveImage", "path,quality", "img.save", "file" to "path", "quality" to "quality||90"); fn("cropImage", "left,right,top,bottom", "img.crop", "l" to "left", "r" to "right", "t" to "top", "b" to "bottom"); fn("resizeImage", "width,height", "img.resize", "w" to "width", "h" to "height")
        fn("flipImage", "horizontal", "img.flip", "dir" to "horizontal?'h':'v'"); fn("rotateImage", "dir,degrees", "img.rotate", "dir" to "dir", "deg" to "degrees"); fn("filterImage", "mode,value", "img.filter", "how" to "({bw:'bw',eblue:'blue',egreen:'green',ered:'red',grey:'gray',alpha:'bright'})[mode]||mode", "value" to "value"); fn("takePhoto", "camera,path,resolution,gallery", "media.photo", "camera" to "camera==1?'front':'rear'", "file" to "path", "gallery" to "!!gallery")
        // Apps and keys
        fn("loadApp", "app,data,hide", "app.launch", "app" to "app", "data" to "data", "hide" to "!!hide"); fn("goHome", "", "app.home"); fn("button", "name", "ui.key", "key" to "({back:'BACK',call:'CALL',camera:'CAMERA',endcall:'ENDCALL',menu:'MENU',volup:'VOLUME_UP',voldown:'VOLUME_DOWN',search:'SEARCH'})[name]||name"); fn("dpad", "direction,times", "ui.key", "key" to "({up:'DPAD_UP',down:'DPAD_DOWN',left:'DPAD_LEFT',right:'DPAD_RIGHT',press:'DPAD_CENTER'})[direction]||direction", "times" to "times||1"); fn("type", "text,times", "ui.type", "text" to "text", "repeat" to "times||1")
        // Screens
        fn("showScene", "name,as,x,y,exit,wait", "scr.show", "screen" to "name", "mode" to "/^Over/.test(as)?'overlay':/^Dialog/.test(as)?'dialog':'fullscreen'", "x" to "((x||0)+100)/2+'%'", "y" to "((y||0)+100)/2+'%'", "wait" to "!!wait"); fn("hideScene", "name", "scr.hide", "screen" to "name"); fn("destroyScene", "name", "scr.hide", "screen" to "name")
        fun part(name: String, params: String, prop: String, value: String) = fn(name, "scene,element,$params", "scr.set", "screen" to "scene", "element" to "element", "prop" to "'$prop'", "value" to value)
        part("elemBackColour", "from,to", "background", "[__hex(from),__hex(to)].filter(Boolean).join(',')"); part("elemTextColour", "colour", "color", "__hex(colour)"); part("elemTextSize", "size", "size", "size"); part("elemVisibility", "visible,ms", "visible", "!!visible"); part("elemBorder", "width,colour", "border", "__hex(colour)")
        fn("elemPosition", "scene,element,orientation,x,y,ms", "scr.place", "screen" to "scene", "element" to "element", "x" to "x", "y" to "y", "ms" to "ms||0")
        // The rest
        fn("setClip", "text,add", "sys.clip_set", "text" to "text", "add" to "!!add"); fn("setAlarm", "hour,minute,message,confirm", "sys.alarm_set", "h" to "hour", "m" to "minute", "label" to "message", "confirm" to "!!confirm"); fn("vibrate", "ms", "alert.vibrate", "ms" to "ms"); fn("vibratePattern", "pattern", "alert.vibrate_pattern", "pattern" to "pattern")
        fn("reboot", "how", "sys.reboot", "type" to "how&&how!='normal'?how:''"); fn("shutdown", "", "sys.reboot", "type" to "'off'"); fn("enableProfile", "name,on", "fl.flow", "what" to "'flow'", "flow" to "name", "set" to "__on(on)")
        fn("popup", "title,text,locked,background,layout,seconds", "ask.message", "title" to "title", "text" to "text", "b1" to "'OK'", "timeout" to "seconds||0"); fn("flashLong", "text", "alert.flash", "text" to "text", "long" to "true"); fn("getVoice", "prompt,model,seconds", "ask.voice", "title" to "prompt", "model" to "model=='web'?'web':'free'", "timeout" to "seconds||30", gives = "voice")
        fn("getLocation", "source,keep,seconds", "loc.get", "source" to "({gps:'gps',net:'network'})[source]||'any'", "timeout" to "seconds||60", gives = "loc"); fn("stopLocation", "", "loc.stop"); fn("lock", "title,code,cancel,remember", "ask.lock", "title" to "title", "key" to "code", "cancel" to "!!cancel", "remember" to "!!remember"); fn("sl4a", "path,terminal", "code.termux", "path" to "path", "terminal" to "!!terminal")
        fn("sendIntent", "action,target,pkg,cls,category,data,mime,extras", "sys.intent", "action" to "action", "target" to "({receiver:'broadcast',activity:'activity',service:'service'})[target]||'broadcast'", "pkg" to "pkg", "cls" to "cls", "data" to "data", "mime" to "mime", "extras" to "[].concat(extras||[]).join('\\n')")
    }

    /** Functions that can't work on today's Android. They return false and say so in the log. */
    private val GONE = mapOf("callBlock" to "Android no longer lets apps block calls you make", "callDivert" to "Android no longer lets apps divert calls", "callRevert" to "Android no longer lets apps divert calls", "setAirplaneRadios" to "Use the Airplane mode radios action", "createScene" to "")
    private val CONVERT = "byteToKbyte:bytes_kb,byteToMbyte:bytes_mb,byteToGbyte:bytes_gb,datetimeToSec:date_seconds,secToDatetime:seconds_datetime,secToDatetimeM:seconds_medium,secToDatetimeL:seconds_long,htmlToText:html_text,celsToFahr:c_f,fahrToCels:f_c,inchToCent:in_cm,centToInch:cm_in,metreToFeet:m_ft,feetToMetre:ft_m,kgToPound:kg_lb,poundToKg:lb_kg,kmToMile:km_mi,mileToKm:mi_km,urlDecode:url_decode,urlEncode:url_encode,binToDec:bin_dec,decToBin:dec_bin,hexToDec:hex_dec,decToHex:dec_hex,base64encode:b64_encode,base64decode:b64_decode,toMd5:md5,toSha1:sha1,toLowerCase:lower,toUpperCase:upper,toUpperCaseFirst:sentence"

    /** Everything a script can call besides [functions]. `__f` is the bridge to Kotlin. */
    private val BASE = """
var fl={get:n=>__f.local(n),set:(n,v)=>__f.setLocal(n,__text(v)),action:(i,a)=>JSON.parse(__f.action(i,JSON.stringify(a||{}))),flash:t=>__f.flash(String(t)),log:t=>__f.log(String(t)),task:(n,a,b)=>__f.runTask(n,__text(a),__text(b)),read:p=>__f.readFile(p),write:(p,t,a)=>__f.writeFile(p,String(t),!!a),shell:(c,r,t)=>__f.shell(c,!!r,t||20),exit:()=>exit()};
function __text(v){return v==null?null:typeof v==='object'?JSON.stringify(v):String(v)}
function __on(b){return b&&b!=='off'&&b!=='false'?'on':'off'}
function __hex(c){return c?'#'+String(c).replace('#',''):''}
function __do(i,a,g){var x={};for(var k in a)if(a[k]!=null)x[k]=String(a[k]);var r=fl.action(i,x);if(!r.ok)__f.log(r.error||i);return g?(r.ok?(r.vars[g]!=null?r.vars[g]:__list(r.vars,g).join('\n')):undefined):r.ok}
function __list(v,g){var l=[],i=1;while(v[g+i]!=null)l.push(v[g+i++]);return l}
function global(n){var v=__f.global(n);return v==null?undefined:v}
function local(n){var v=__f.local(n);return v==null?undefined:v}
function setGlobal(n,v){__f.setGlobal(n,__text(v))}
function setLocal(n,v){__f.setLocal(n,__text(v))}
function flash(t){__f.flash(String(t));return true}
function performTask(n,p,a,b){return __f.runTask(n,__text(a),__text(b))}
function readFile(p){var t=__f.readFile(p);return t==null?undefined:t}
function writeFile(p,t,a){return __f.writeFile(p,String(t),!!a)}
function shell(c,r,t){var o=__f.shell(c,!!r,t||20);return o==null?undefined:o}
function wait(ms){__f.pause(ms||0)}
function profileActive(n){return __f.active(n)}
function taskRunning(n){return __f.running(n)}
function convert(v,t){return __do('var.convert',{name:'given',how:__how[t]||t,given:v,'var':'got'},'got')}
function elemText(s,e,p,t){if(p!=='repl'){var r=fl.action('scr.get',{screen:s,element:e,prop:'text','var':'was'});var w=r.vars&&r.vars.was||'';t=p==='start'?String(t)+w:w+String(t)}return __do('scr.set',{screen:s,element:e,prop:'text',value:t})}
function settings(p){return __f.settings(p||'all')}
function stopTask(e){__f.stop(!!e);exit()}
"""

    /** The library, to put in front of a script. In web pages on a screen the same functions also hang off `tk`. */
    val js: String by lazy {
        buildString {
            append(BASE.trim()).append('\n')
            append("var __how={").append(CONVERT.split(',').joinToString(",") { it.substringBefore(':') + ":'" + it.substringAfter(':') + "'" }).append("};\n")
            functions.forEach { f -> append("function ${f.name}(${f.params}){return __do('${f.action}',{${f.args.entries.joinToString(",") { "'${it.key}':${it.value}" }}}${if (f.gives.isEmpty()) "" else ",'${f.gives}'"})}\n") }
            GONE.forEach { (n, why) -> append("function $n(){${if (why.isEmpty()) "return true" else "__f.log('$n: $why');return false"}}\n") }
        }
    }
    internal val gone: Map<String, String> get() = GONE
    internal val conversions: List<String> get() = CONVERT.split(',').map { it.substringBefore(':') }
    val names: List<String> get() = functions.map { it.name } + GONE.keys + Regex("^function ([a-z]\\w*)", RegexOption.MULTILINE).findAll(BASE).map { it.groupValues[1] } + "exit"

    private val WORDS = "break case catch class const continue debugger default delete do else enum export extends false finally for function if import in instanceof let new null return static super switch this throw true try typeof var void while with yield await fl window document arguments eval undefined".split(' ').toSet()
    fun usable(name: String) = VAR_NAME.matches(name) && name !in WORDS && name !in names
    private val MADE = Regex("\\b(?:var|let|const)\\s+([a-z][A-Za-z0-9_]*)|,\\s*([a-z][A-Za-z0-9_]*)\\s*=(?!=)")
    /** Names a script makes for itself. The ones that turn out to be plain values become variables of the task. */
    fun made(code: String): Set<String> = MADE.findAll(code).map { it.groupValues[1].ifEmpty { it.groupValues[2] } }.filter { usable(it) && !isGlobalName(it) }.take(200).toSet()

    /**
     * [code] with the task's variables in front of it as plain JavaScript ones, and what's left in them handed back at the end.
     * It ends as 'ok', or as what went wrong. One that can't even be read gives nothing at all.
     * [values] are single values and [lists] whole lists, which count from 0 in JavaScript. [quote] writes text as a JavaScript string.
     */
    fun wrap(code: String, libs: String, values: Map<String, String>, lists: Map<String, List<String>>, quote: (String) -> String): String {
        val v = values.filterKeys(::usable); val l = lists.filterKeys { usable(it) && it !in v }; val made = made(code) - v.keys - l.keys
        fun arr(x: List<String>) = x.joinToString(",", "[", "]", transform = quote)
        val start = v.entries.joinToString("") { "var ${it.key}=${quote(it.value)};" } + l.entries.joinToString("") { "var ${it.key}=${arr(it.value)};" }
        fun keep(n: String, was: String) = "try{if(typeof $n!=='function')__keep('$n',typeof $n==='undefined'?undefined:$n,$was)}catch(e){}"
        val end = v.entries.joinToString("") { keep(it.key, quote(it.value)) } + l.entries.joinToString("") { keep(it.key, arr(it.value)) } + made.joinToString("") { keep(it, "undefined") }
        return "(function(){try{\n$js\nconsole.log=(...t)=>__f.log(t.map(__text).join(' '));var tk=window;var __saved=false,__save=()=>{};" +
            // Scripts often use names without declaring them, so the functions go where every script finds them.
            "[${names.joinToString(",") { "'$it'" }}].forEach(n=>{try{window[n]=eval(n)}catch(e){}});window.fl=fl;" +
            "function __keep(n,v,was){if(v===undefined){if(was!==undefined)__f.setLocal(n,null);return}if(Array.isArray(v)&&v.every(x=>x===null||typeof x!=='object')){if(JSON.stringify(v.map(String))!==JSON.stringify(was))__f.setList(n,JSON.stringify(v.map(x=>x==null?'':String(x))));return}var t=__text(v);if(t!==was)__f.setLocal(n,t)}" +
            "function exit(){__save();__f.exit()}\n(function(){__save=__done;$start\n$libs\n$code\n;function __done(){$end}}).call(window);__save();return 'ok'}catch(e){return String(e&&e.stack||e)}})()"
    }
}
