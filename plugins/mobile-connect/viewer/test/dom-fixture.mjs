// Minimal DOM test double used only by the Node UI integration test. It models
// DOM structure/handlers and fullscreen promises, not browser layout/rendering.
class Classes {
  constructor(node){this.node=node}
  list(){return this.node.className.split(/\s+/).filter(Boolean)}
  contains(v){return this.list().includes(v)}
  add(...values){this.node.className=[...new Set([...this.list(),...values])].join(' ')}
  remove(...values){this.node.className=this.list().filter(x=>!values.includes(x)).join(' ')}
  toggle(v,force){const yes=force??!this.contains(v);if(yes)this.add(v);else this.remove(v);return yes}
}
function matches(node,selector){
  return selector.split(',').some(s=>{
    s=s.trim();if(s.startsWith('#'))return node.id===s.slice(1);
    const tag=s.match(/^[a-zA-Z][\w-]*/)?.[0];if(tag&&node.tagName!==tag.toUpperCase())return false;
    for(const m of s.matchAll(/\.([\w-]+)/g))if(!node.classList.contains(m[1]))return false;
    for(const m of s.matchAll(/\[([\w-]+)(?:="([^"]*)")?\]/g)){
      const val=node.getAttribute(m[1]);if(val===null||m[2]!==undefined&&val!==m[2])return false;
    }
    return true;
  });
}
class Node {
  constructor(tag,doc){this.tagName=tag.toUpperCase();this.doc=doc;this.children=[];this.parentNode=null;this.className='';this.classList=new Classes(this);this.attrs=new Map();this.listeners=new Map();this.dataset={};this.hidden=false;this.disabled=false;this.style={setProperty:(k,v)=>this.style[k]=String(v),removeProperty:k=>delete this.style[k]};this.value='';this.scrollTop=0;this.clientWidth=390;this.clientHeight=450;this.complete=true;this.naturalWidth=640;this.naturalHeight=480;this._text=''}
  get firstElementChild(){return this.children[0]??null}
  get lastElementChild(){return this.children.at(-1)??null}
  get id(){return this.attrs.get('id')||''}
  get textContent(){return this._text+this.children.map(n=>n.textContent).join('')}
  set textContent(t){this.replaceChildren();this._text=String(t)}
  setAttribute(k,v){v=String(v);this.attrs.set(k,v);if(k==='class')this.className=v;if(k==='hidden')this.hidden=true;if(k==='value')this.value=v;if(k.startsWith('data-'))this.dataset[k.slice(5).replace(/-([a-z])/g,(_,x)=>x.toUpperCase())]=v}
  getAttribute(k){if(k==='class')return this.className;if(k.startsWith('data-'))return this.dataset[k.slice(5).replace(/-([a-z])/g,(_,x)=>x.toUpperCase())]??null;return this.attrs.get(k)??null}
  removeAttribute(k){this.attrs.delete(k);if(k==='hidden')this.hidden=false;if(k==='src')this.src=''}
  toggleAttribute(k,v){if(v??!this.attrs.has(k))this.setAttribute(k,'');else this.removeAttribute(k)}
  append(...nodes){for(const node of nodes){if(node.tagName==='#FRAGMENT'){this.append(...[...node.children]);continue}node.remove();node.parentNode=this;this.children.push(node)}}
  prepend(...nodes){for(const node of [...nodes].reverse()){node.remove();node.parentNode=this;this.children.unshift(node)}}
  replaceChildren(...nodes){for(const node of this.children)node.parentNode=null;this.children=[];this._text='';this.append(...nodes)}
  remove(){if(this.parentNode){this.parentNode.children=this.parentNode.children.filter(n=>n!==this);this.parentNode=null}}
  replaceWith(node){if(!this.parentNode)return;const p=this.parentNode,i=p.children.indexOf(this);this.remove();node.remove();p.children.splice(i,0,node);node.parentNode=p}
  querySelectorAll(selector){const out=[];for(const node of this.children){if(matches(node,selector))out.push(node);out.push(...node.querySelectorAll(selector))}return out}
  querySelector(selector){return this.querySelectorAll(selector)[0]??null}
  closest(selector){for(let node=this;node;node=node.parentNode)if(matches(node,selector))return node;return null}
  contains(node){for(let n=node;n;n=n.parentNode)if(n===this)return true;return false}
  addEventListener(name,fn,opts){if(!this.listeners.has(name))this.listeners.set(name,[]);this.listeners.get(name).push({fn,capture:!!opts?.capture})}
  removeEventListener(name,fn){this.listeners.set(name,(this.listeners.get(name)||[]).filter(n=>n.fn!==fn))}
  dispatch(name,props={}){const e={target:this,cancelable:true,preventDefault(){this.prevented=true},stopPropagation(){this.stopped=true},stopImmediatePropagation(){this.stopped=true},...props};for(const {fn} of (this.listeners.get(name)||[]).slice().sort((a,b)=>Number(b.capture)-Number(a.capture))){fn(e);if(e.stopped)return e}this['on'+name]?.(e);return e}
  click(){if(!this.disabled)return this.onclick?.({target:this,preventDefault(){}})}
  focus(){} select(){} setSelectionRange(){} setPointerCapture(){} releasePointerCapture(){}
  getBoundingClientRect(){const width=this.id==='viewer'?390:160,height=this.id==='viewer'?450:180;return {left:0,top:80,right:width,bottom:80+height,width,height}}
  showModal(){this.open=true}
  close(){this.open=false;queueMicrotask(()=>this.onclose?.())}
  requestFullscreen(){this.doc.fullscreenElement=this;this.doc.dispatch('fullscreenchange');return Promise.resolve()}
  getContext(){return {putImageData:data=>{this.pixels=new Uint8ClampedArray(data.data)},fillRect(){}}}
  play(){this.paused=false;return Promise.resolve()} pause(){this.paused=true} load(){}
}
export function createDom(html){
  const doc=new Node('#document',null);doc.doc=doc;
  doc.createElement=t=>new Node(t,doc);doc.createElementNS=(_ns,t)=>new Node(t,doc);doc.createDocumentFragment=()=>new Node('#fragment',doc);
  doc.getElementById=id=>doc.querySelector('#'+id);doc.exitFullscreen=()=>{doc.fullscreenElement=null;doc.dispatch('fullscreenchange');return Promise.resolve()};
  doc.fullscreenEnabled=true;doc.fullscreenElement=null;doc.elementFromPoint=()=>doc.hitTarget;
  const stack=[doc],voids=new Set(['meta','link','input','img','br','hr','source']);
  for(const m of html.matchAll(/<\/?[a-zA-Z][^>]*>|[^<]+/g)){
    const tok=m[0];if(tok.startsWith('</')){const name=tok.match(/^<\/([\w-]+)/)?.[1]?.toUpperCase();while(stack.length>1){if(stack.pop().tagName===name)break}continue}
    if(tok.startsWith('<')){
      const name=tok.match(/^<([\w-]+)/)?.[1];if(!name)continue;const node=doc.createElement(name);
      const attrs=tok.slice(name.length+1,-1);
      for(const a of attrs.matchAll(/([\w:-]+)(?:="([^"]*)")?/g))node.setAttribute(a[1],a[2]??'');
      stack.at(-1).append(node);if(!voids.has(name)&&!tok.endsWith('/>'))stack.push(node);
    }else if(tok.trim()&&!tok.includes('!doctype'))stack.at(-1)._text+=tok;
  }
  doc.body=doc.querySelector('body');doc.documentElement=doc.querySelector('html');
  return doc;
}
