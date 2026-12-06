namespace Nitrate.Companion.Nights;

/// <summary>
/// The guest's page for a movie night: one HTML page with its style and script inline (allowed by
/// the response's nonce only), talking to <c>/Nitrate/Night/{code}/…</c> on this server and nothing
/// else. The guest's id is kept in their browser for this code only. No account names, only titles
/// and counts; words, no emoji.
/// </summary>
public static class GuestPage
{
    /// <summary>The page, with <paramref name="nonce"/> on its style and script.</summary>
    public static string Html(string nonce) => Template.Replace("{{nonce}}", nonce, StringComparison.Ordinal);

    private const string Template = """
<!doctype html>
<html lang="en"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<meta name="robots" content="noindex,nofollow"><title>Movie night</title>
<style nonce="{{nonce}}">
:root{color-scheme:dark;--bg:#121014;--card:#221e27;--ink:#f3eff5;--soft:#a69fae;--accent:#ef5a6f}
*{box-sizing:border-box}body{margin:0;background:var(--bg);color:var(--ink);font:16px/1.45 system-ui,-apple-system,"Segoe UI",sans-serif}
main{max-width:520px;margin:0 auto;padding:20px 16px 48px}h1{font-size:26px;margin:4px 0 2px}h2{font-size:17px;margin:22px 0 8px}
.soft{color:var(--soft);font-size:14px}.row{display:grid;grid-template-columns:48px 1fr auto;gap:12px;align-items:center;background:var(--card);border-radius:12px;padding:8px;margin:8px 0}
.row img,.row .ph{width:48px;height:72px;border-radius:6px;object-fit:cover;background:#3a3440}
.row b{display:block}button{font:inherit;border:0;border-radius:999px;padding:10px 16px;background:#2b2631;color:var(--ink);cursor:pointer;min-height:44px}
button.main{background:var(--ink);color:#151217;font-weight:700;width:100%}button.on{background:var(--accent);color:#fff}
input{font:inherit;width:100%;padding:12px;border-radius:10px;border:1px solid #3a3440;background:#26222c;color:var(--ink);margin:6px 0}
#msg{color:#ffb4a8;min-height:1.2em}.hidden{display:none}
</style></head>
<body><main>
<h1 id="title">Movie night</h1><div class="soft" id="sub"></div><div id="msg" role="status"></div>
<section id="join" class="hidden"><label for="name">Your first name</label><input id="name" autocomplete="given-name" maxlength="20"><button class="main" id="joinBtn">Join</button>
<p class="soft">Your name is shown on the TV and is removed when the night ends. Nothing else is kept.</p></section>
<section id="in" class="hidden">
<h2 id="picksHead" class="hidden">Vote for tonight</h2><div id="picks"></div>
<div id="addBox"><h2>Add a title</h2><input id="q" placeholder="Search movies and TV" autocomplete="off" aria-label="Search movies and TV"><div id="found"></div></div>
<h2>Tonight's queue</h2><p class="soft">Tap Up to move a title higher.</p><div id="queue"></div></section>
<section id="over" class="hidden"><p>This movie night has ended.</p></section>
</main>
<script nonce="{{nonce}}">
(function(){
var code=decodeURIComponent(location.pathname.split('/').filter(Boolean).pop()||'');
var base=location.pathname.replace(/\/$/,''), root=base.slice(0,base.indexOf('/Nitrate/'));
var key='nitrate-night-'+code, guest=null;
try{guest=localStorage.getItem(key)}catch(e){}
function $(id){return document.getElementById(id)}
function el(tag,text,cls){var e=document.createElement(tag);if(text!=null)e.textContent=text;if(cls)e.className=cls;return e}
function mins(ms){if(!ms)return'';var m=Math.round(ms/60000);return m>=60?Math.floor(m/60)+'h '+(m%60)+'m':m+'m'}
function facts(t){return [t.Kind==='Series'?'Show':'Film',t.Year,mins(t.RuntimeMs),t.Rating].filter(Boolean).join(' · ')}
function pic(id){var i=el('img');i.alt='';i.loading='lazy';i.src=root+'/Items/'+id+'/Images/Primary?maxHeight=216';i.onerror=function(){i.replaceWith(el('div',null,'ph'))};return i}
function say(t){$('msg').textContent=t||''}
function call(method,path,body){
  return fetch(base+path,{method:method,headers:body?{'Content-Type':'application/json'}:{},body:body?JSON.stringify(body):undefined})
    .then(function(r){if(r.status===404){over();throw new Error('ended')}return r.text().then(function(t){if(!r.ok)throw new Error(t.replace(/^"|"$/g,'')||'Something went wrong.');return t?JSON.parse(t):null})});
}
function over(){$('join').className='hidden';$('in').className='hidden';$('over').className='';$('sub').textContent='';try{localStorage.removeItem(key)}catch(e){}}
function show(v){
  $('title').textContent='Movie night';$('sub').textContent=v.HostName+"'s living room"+(v.Name?' · Hi '+v.Name:'');
  if(!v.Joined){$('join').className='';$('in').className='hidden';return}
  $('join').className='hidden';$('in').className='';$('addBox').className=v.CanAdd?'':'hidden';
  var p=$('picks');p.textContent='';$('picksHead').className=v.Picks.length?'':'hidden';
  v.Picks.forEach(function(k){var t=k.Title||{Name:'A title',Kind:'Movie'};var r=el('div',null,'row');r.appendChild(pic(t.Id||k.ItemId));
    var d=el('div');d.appendChild(el('b',t.Name));d.appendChild(el('span',facts(t)+' · '+(k.Votes===1?'1 vote':k.Votes+' votes'),'soft'));r.appendChild(d);
    var b=el('button',v.MyVote===k.ItemId?'Your vote':'Vote',v.MyVote===k.ItemId?'on':'');b.onclick=function(){call('POST','/Vote',{Guest:guest,ItemId:k.ItemId}).then(show).catch(function(e){say(e.message)})};r.appendChild(b);p.appendChild(r)});
  var q=$('queue');q.textContent='';if(!v.Queue.length)q.appendChild(el('p','The queue is empty.','soft'));
  v.Queue.forEach(function(t){var r=el('div',null,'row');r.appendChild(pic(t.ItemId));var d=el('div');d.appendChild(el('b',t.Name));
    d.appendChild(el('span',facts(t)+(t.Mine?' · Added by you':''),'soft'));r.appendChild(d);
    var b=el('button','Up · '+t.Ups,t.UpByMe?'on':'');b.setAttribute('aria-label',(t.UpByMe?'Remove your vote for ':'Vote up ')+t.Name+', '+t.Ups+(t.Ups===1?' vote':' votes'));
    b.onclick=function(){call('POST','/Up',{Guest:guest,ItemId:t.ItemId,Up:!t.UpByMe}).then(show).catch(function(e){say(e.message)})};r.appendChild(b);q.appendChild(r)});
}
function load(){return call('GET','/State'+(guest?'?guest='+encodeURIComponent(guest):'')).then(show).catch(function(e){if(e.message!=='ended')say(e.message)})}
$('joinBtn').onclick=function(){call('POST','/Join',{Name:$('name').value}).then(function(j){guest=j.Guest;try{localStorage.setItem(key,guest)}catch(e){}say('');show(j.Night)}).catch(function(e){if(e.message!=='ended')say(e.message)})};
var t=null;$('q').oninput=function(){clearTimeout(t);var s=$('q').value.trim();t=setTimeout(function(){var f=$('found');f.textContent='';if(s.length<2)return;
  call('GET','/Search?guest='+encodeURIComponent(guest)+'&q='+encodeURIComponent(s)).then(function(list){f.textContent='';if(!list.length)f.appendChild(el('p','Nothing found that can be added tonight.','soft'));
    list.forEach(function(x){var r=el('div',null,'row');r.appendChild(pic(x.Id));var d=el('div');d.appendChild(el('b',x.Name));d.appendChild(el('span',facts(x),'soft'));r.appendChild(d);
      var b=el('button','Add');b.onclick=function(){call('POST','/Add',{Guest:guest,ItemId:x.Id}).then(function(v){f.textContent='';$('q').value='';say('Added '+x.Name);show(v)}).catch(function(e){say(e.message)})};r.appendChild(b);f.appendChild(r)})}).catch(function(e){say(e.message)})},350)};
load();setInterval(function(){if(!document.hidden&&$('over').className)load()},8000);
})();
</script></body></html>
""";
}
