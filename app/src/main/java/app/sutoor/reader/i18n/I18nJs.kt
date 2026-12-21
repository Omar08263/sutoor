package app.sutoor.reader.i18n

import org.json.JSONArray
import org.json.JSONObject

/** Options for one injection into an EPUB resource. */
data class ReaderTextOptions(
    val diacritics: DiacriticsMode = DiacriticsMode.SHOW,
    val kashida: Boolean = false,
    val bidiAuto: Boolean = true,
    val poetry: Boolean = true,
    val quranProtect: Boolean = true,
    val verseLinks: Boolean = true,
    val lang: String? = null,          // detected/declared book language, set on <html lang> when missing (#78 hyphenation, #77 fonts)
    val scriptFonts: Boolean = true,   // only when the user kept the "original" font
)

/**
 * The text layer injected into each EPUB page (WebView) — idempotent and reversible, never touching the file:
 *  #58/#59 diacritics show/light/hide (original text kept per text node in a WeakMap),
 *  #62 kashida justification (per measured line: the line's slack is filled with tatweel at classic joining points),
 *  #63 dir=auto per block for mixed Arabic/English books,
 *  #65 classical verse (two hemistichs separated by *** / … / wide gap / tab) laid out in two aligned halves,
 *  #66 Quran detection (ornate brackets ﴿﴾, end-of-ayah U+06DD, Uthmani alef wasla + dense marks) → protected block:
 *      mushaf font, never stripped, never kashida-stretched, data-sutoor-quran for TTS/AI guards,
 *  #67 verse references «(البقرة: 255)» / «[2:255]» → tappable link handled in-app (VerseLinks),
 *  #77/#78 lang attribute + per-script font stacks and hyphenation off for Arabic/Hebrew/Persian.
 */
object I18nJs {
    const val VERSE_HOST = "verse.sutoor.invalid"

    fun surahNamesJson(): String {
        val o = JSONObject()
        QuranMeta.surahs.forEach { s ->
            o.put(ArabicText.normalize(s.name), s.index)
            o.put(ArabicText.normalize(s.name).removePrefix("ال"), s.index)
            o.put(s.tname.lowercase().replace(Regex("[^a-z]"), ""), s.index)
        }
        o.put("_ayas", JSONArray(QuranMeta.surahs.map { it.ayas }))
        return o.toString()
    }

    fun script(o: ReaderTextOptions, surahs: String = surahNamesJson()): String {
        // Built by hand (no org.json) so the script is testable on the plain JVM.
        val lang = o.lang?.takeIf { Regex("[A-Za-z]{2,3}(-[A-Za-z0-9]{2,8})*").matches(it) }?.let { "\"$it\"" } ?: "null"
        val opts = "{\"diac\":\"${o.diacritics.name}\",\"kashida\":${o.kashida},\"bidi\":${o.bidiAuto},\"poetry\":${o.poetry}," +
            "\"quran\":${o.quranProtect},\"verses\":${o.verseLinks},\"lang\":$lang,\"fonts\":${o.scriptFonts}}"
        return "(function(o,SUR){$JS})($opts,$surahs);"
    }

    // Plain ES5 so it runs on every WebView back to API 26.
    private val JS = """
var W=window,D=document;if(!D.body)return 'nobody';
var st=W.__sutoorI18n||(W.__sutoorI18n={orig:new WeakMap(),sig:''});
var MK=/[\u064B-\u065F\u0670\u06D6-\u06DC\u06DF-\u06E4\u06E7\u06E8\u06EA-\u06ED\u08D3-\u08FF]/g;
var LT=/[\u0620-\u064A\u0671-\u06D3]/g;
var NOJOIN='\u0627\u062F\u0630\u0631\u0632\u0648\u0629\u0649\u0621\u0623\u0625\u0622\u0624\u0671\u0698\u0688\u0691\u06C6\u06D5';
function cnt(s,r){var m=s.match(r);return m?m.length:0}
function isQuran(t){if(/[\u06DD\uFD3E\uFD3F]/.test(t))return true;var l=cnt(t,LT);if(l<16)return false;return cnt(t,/\u0671/g)>=2&&cnt(t,MK)/l>0.55}
function norm(s){return s.replace(MK,'').replace(/\u0640/g,'').replace(/[\u0623\u0625\u0622\u0671]/g,'\u0627').replace(/\u0649/g,'\u064A').replace(/\u0629/g,'\u0647').replace(/^\u0633\u0648\u0631\u0629\s+/,'').replace(/\s+/g,' ').trim()}
function dig(s){return parseInt(s.replace(/[\u0660-\u0669]/g,function(c){return c.charCodeAt(0)-0x660}).replace(/[\u06F0-\u06F9]/g,function(c){return c.charCodeAt(0)-0x6F0}),10)}
function light(s){var out='',n=0;for(var i=0;i<s.length;i++){var c=s.charAt(i),k=s.charCodeAt(i);
 if((k>=0x620&&k<=0x64A)||(k>=0x671&&k<=0x6D3)){n++;out+=c}
 else if(MK.test(c)){MK.lastIndex=0;if(k===0x651||(k>=0x64B&&k<=0x64D)||(k===0x64F&&n===1))out+=c}
 else{if(k!==0x640)n=0;out+=c}}return out}
MK.lastIndex=0;
var html=D.documentElement;
if(o.lang&&!html.getAttribute('lang')&&!html.getAttribute('xml:lang'))html.setAttribute('lang',o.lang);
var lang=(html.getAttribute('lang')||html.getAttribute('xml:lang')||o.lang||'').toLowerCase();
// styles
var css=D.getElementById('sutoor-i18n-css');if(!css){css=D.createElement('style');css.id='sutoor-i18n-css';(D.head||html).appendChild(css)}
var rules='.sutoor-quran{font-family:"Amiri Quran","Amiri","Scheherazade New",serif!important;line-height:2.1!important;text-align:justify}'+
 '.sutoor-verse{text-decoration:underline dotted;text-underline-offset:3px;color:inherit}'+
 '.sutoor-bayt{display:flex;flex-wrap:wrap;justify-content:space-between;column-gap:1.5em;text-indent:0!important}'+
 '.sutoor-bayt>span{flex:1 1 42%;text-align:justify;text-align-last:justify;min-width:9em}'+
 ':lang(ar),:lang(fa),:lang(ur),:lang(ckb),:lang(he),:lang(iw){-webkit-hyphens:none!important;hyphens:none!important}';
if(o.fonts)rules+=':lang(ur){font-family:"Noto Nastaliq Urdu",serif;line-height:2.2}:lang(he),:lang(iw){font-family:"Noto Serif Hebrew","Noto Sans Hebrew",serif}'+
 ':lang(hi){font-family:"Noto Serif Devanagari","Noto Sans Devanagari",serif;line-height:1.7}:lang(ja),:lang(zh){line-height:1.7}';
// v4.0 Dark-mode WCAG contrast guard: prevents publisher hardcoded dark inline text colors from vanishing on dark pages
var bgC=getComputedStyle(D.body).backgroundColor||'';var mBg=bgC.match(/(\d+),\s*(\d+),\s*(\d+)/);
if(mBg&&((+mBg[1]*299+ +mBg[2]*587+ +mBg[3]*114)/1000)<85){rules+='body *:not(img):not(svg){background-color:transparent!important}p,span,div,li,blockquote,td,th,h1,h2,h3,h4,h5,h6{color:inherit!important}a{color:#E6BA56!important}';}
css.textContent=rules;
// blocks: Quran detection + bidi + poetry
var blocks=D.body.querySelectorAll('p,li,blockquote,h1,h2,h3,h4,h5,h6,dd,dt,td,th,div');
var POEM=/^(.{6,90}?)\s*(?:\*\s?\*\s?\*|\u2026|\.\.\.|\u066D|\u2042|\t|\s{3,}|\s[-\u2013\u2014]{2,}\s)\s*(.{6,90})$/;
for(var i=0;i<blocks.length;i++){var b=blocks[i];
 if(b.tagName==='DIV'&&b.querySelector('p,div,li,blockquote,table'))continue;
 if(b.__sq===undefined){b.__sq=isQuran(b.textContent||'');if(b.__sq){b.classList.add('sutoor-quran');b.setAttribute('data-sutoor-quran','1')}}
 if(o.bidi){if(!b.hasAttribute('dir')){b.setAttribute('dir','auto');b.setAttribute('data-sdir','1')}}
 else if(b.getAttribute('data-sdir')){b.removeAttribute('dir');b.removeAttribute('data-sdir')}
 var isB=b.classList.contains('sutoor-bayt');
 if(o.poetry&&!isB&&!b.__sq&&b.children.length===0){var t=(b.textContent||'').trim();var m=POEM.exec(t);
  if(m&&cnt(t,LT)>6){b.__sorig=b.innerHTML;b.innerHTML='';var a=D.createElement('span'),c=D.createElement('span');a.textContent=m[1].trim();c.textContent=m[2].trim();b.appendChild(a);b.appendChild(c);b.classList.add('sutoor-bayt')}}
 else if(!o.poetry&&isB&&b.__sorig!==undefined){b.innerHTML=b.__sorig;b.classList.remove('sutoor-bayt')}
}
function collect(){var tw=D.createTreeWalker(D.body,NodeFilter.SHOW_TEXT,null,false),r=[],n;while((n=tw.nextNode())){var p=n.parentNode&&n.parentNode.nodeName;if(p==='SCRIPT'||p==='STYLE')continue;r.push(n)}return r}
function inQuran(n){var e=n.parentNode;while(e&&e!==D.body){if(e.__sq)return true;e=e.parentNode}return false}
var nodes=collect(),n,i;
if(o.verses){var VR=/([\(\[\uFD3F]\s*)(?:(?:\u0633\u0648\u0631\u0629\s+)?([\u0621-\u064A\u0671\u064B-\u0652 ]{2,24}?)\s*[:\u060C,]?\s*(?:\u0627\u0644\u0622\u064A\u0629\s*|\u0622\u064A\u0629\s*|\u0627\u0644\u0622\u064A\u0627\u062A\s*)?|([A-Za-z\-' ]{3,24}?)\s*|)(?:(\d{1,3})\s*:\s*)?([0-9\u0660-\u0669\u06F0-\u06F9]{1,3})(?:\s*[-\u2013]\s*([0-9\u0660-\u0669\u06F0-\u06F9]{1,3}))?\s*([\)\]\uFD3E])/g;
 for(i=0;i<nodes.length;i++){n=nodes[i];if(n.__sv||!n.parentNode||(n.parentNode.closest&&n.parentNode.closest('a')))continue;n.__sv=1;var s=st.orig.get(n);if(s===undefined)s=n.nodeValue;var mm,last=0,frag=null;VR.lastIndex=0;
  while((mm=VR.exec(s))){var su=0;if(mm[4])su=parseInt(mm[4],10);else if(mm[2]){var k=norm(mm[2]);if(k.length<3&&mm[0].indexOf('\u0633\u0648\u0631\u0629')<0)continue;su=SUR[k]||SUR[k.replace(/^\u0627\u0644/,'')]||0}else if(mm[3]){su=SUR[mm[3].toLowerCase().replace(/[^a-z]/g,'')]||0}
   var ay=dig(mm[5]);if(!su||su>114||!ay||ay>SUR._ayas[su-1])continue;var to=mm[6]?Math.min(dig(mm[6]),SUR._ayas[su-1]):ay;
   if(!frag)frag=D.createDocumentFragment();var t1=D.createTextNode(s.substring(last,mm.index));st.orig.set(t1,t1.nodeValue);frag.appendChild(t1);
   var a2=D.createElement('a');a2.className='sutoor-verse';a2.href='https://$VERSE_HOST/'+su+'/'+ay+(to>ay?'-'+to:'');var t2=D.createTextNode(mm[0]);st.orig.set(t2,mm[0]);a2.appendChild(t2);frag.appendChild(a2);last=mm.index+mm[0].length}
  if(frag){var t3=D.createTextNode(s.substring(last));st.orig.set(t3,t3.nodeValue);frag.appendChild(t3);n.parentNode.replaceChild(frag,n)}}}
// text nodes: diacritics recomputed from the original text
nodes=collect();
for(i=0;i<nodes.length;i++){n=nodes[i];var orig=st.orig.get(n);if(orig===undefined){orig=n.nodeValue;st.orig.set(n,orig)}
 var v=orig;if(!(o.quran&&inQuran(n))){if(o.diac==='HIDE'){v=orig.replace(MK,'');MK.lastIndex=0}else if(o.diac==='LIGHT')v=light(orig)}
 if(n.nodeValue!==v){n.nodeValue=v;st.sig=''}}
// kashida: fill each justified Arabic line's slack with tatweel (measured), skipping Quran and verse halves
var sig=[o.kashida,o.diac,W.innerWidth,W.innerHeight,getComputedStyle(D.body).fontSize].join('|');
if(o.kashida&&st.sig!==sig){st.sig=sig;
 var probe=D.createElement('span');probe.textContent='\u0640\u0640\u0640\u0640\u0640\u0640\u0640\u0640\u0640\u0640';probe.style.cssText='position:absolute;visibility:hidden;white-space:nowrap';
 var ps=D.body.querySelectorAll('p');
 for(i=0;i<ps.length&&i<400;i++){var P=ps[i];if(P.__sq||P.classList.contains('sutoor-bayt'))continue;var cs=getComputedStyle(P);if(cs.textAlign!=='justify'||cnt(P.textContent,LT)<20)continue;
  P.appendChild(probe);var tW=probe.getBoundingClientRect().width/10;P.removeChild(probe);if(!(tW>0.5))continue;
  var words=[],w2=D.createTreeWalker(P,NodeFilter.SHOW_TEXT,null,false),tn;
  while((tn=w2.nextNode())){if(inQuran(tn))continue;var re=/[\u0620-\u064A\u0671-\u06D3\u064B-\u065F\u0640]{3,}/g,wm;while((wm=re.exec(tn.nodeValue))){var r=D.createRange();r.setStart(tn,wm.index);r.setEnd(tn,wm.index+wm[0].length);var rc=r.getClientRects();if(rc.length!==1)continue;words.push({n:tn,i:wm.index,w:wm[0],r:rc[0]})}}
  var lines={};for(var j=0;j<words.length;j++){var key=Math.round(words[j].r.top);(lines[key]=lines[key]||[]).push(words[j])}
  var keys=Object.keys(lines).sort(function(a,b){return a-b});var col=P.getBoundingClientRect();
  var ins=[];
  for(var q=0;q<keys.length-1;q++){var L=lines[keys[q]];var minX=1e9,maxX=-1e9;for(j=0;j<L.length;j++){minX=Math.min(minX,L[j].r.left);maxX=Math.max(maxX,L[j].r.right)}
   var cw=col.right-col.left,fr=P.getClientRects();for(var f=0;f<fr.length;f++){if(fr[f].top<=L[0].r.top+1&&fr[f].bottom>=L[0].r.bottom-1&&fr[f].left<=minX+1&&fr[f].right>=maxX-1){cw=fr[f].width;break}}
   var slack=cw-(maxX-minX)-parseFloat(cs.paddingLeft||0)-parseFloat(cs.paddingRight||0);var k2=Math.floor(slack/tW*0.85);if(k2<=0)continue;
   for(j=0;j<L.length&&k2>0;j++){var wd=L[j].w;for(var x=wd.length-2;x>=1;x--){var ch=wd.charAt(x),nx=wd.charAt(x+1);if(NOJOIN.indexOf(ch)<0&&/[\u0620-\u064A\u0671-\u06D3]/.test(ch)&&/[\u0620-\u064A\u0671-\u06D3]/.test(nx)){ins.push({n:L[j].n,at:L[j].i+x+1});k2--;break}}}}
  ins.sort(function(a,b){return a.n===b.n?b.at-a.at:0});for(j=0;j<ins.length;j++){var v2=ins[j].n.nodeValue;ins[j].n.nodeValue=v2.substring(0,ins[j].at)+'\u0640'+v2.substring(ins[j].at)}}
}
var txt=(D.body.innerText||'').substring(0,3000);
return JSON.stringify({lang:lang,quran:D.querySelectorAll('[data-sutoor-quran]').length,sample:txt});
""".trimIndent()
}
