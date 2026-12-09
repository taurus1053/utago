import re,glob,colorsys,os,sys  # 실행: python scripts/gen-dark-css.py (저장소 루트에서)
SRC=os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)),'..','frontend-web','src'))
files=sorted(glob.glob(SRC+'/components/*.css')+glob.glob(SRC+'/pages/*.css'))
P='html[data-theme="dark"]'
HEX=re.compile(r'#([0-9a-fA-F]{8}|[0-9a-fA-F]{6}|[0-9a-fA-F]{3})\b')
RGBA=re.compile(r'rgba?\(\s*(\d+)\s*,\s*(\d+)\s*,\s*(\d+)\s*(?:,\s*([\d.]+)\s*)?\)')
def parse_hex(h):
    if len(h)==3: h=''.join(c*2 for c in h)
    return int(h[0:2],16)/255,int(h[2:4],16)/255,int(h[4:6],16)/255,h[6:8]
def to_hex(r,g,b,a=''):
    f=lambda x:max(0,min(255,round(x*255)))
    return '#%02x%02x%02x%s'%(f(r),f(g),f(b),a)
def clamp(x,a,b): return max(a,min(b,x))
def info(r,g,b):
    h,l,s=colorsys.rgb_to_hls(r,g,b); chroma=max(r,g,b)-min(r,g,b); return h,l,s,chroma
def mk(h,l,s): return colorsys.hls_to_rgb(h,clamp(l,0,1),clamp(s,0,1))
def is_accent(l,chroma): return chroma>=0.22 and 0.28<=l<=0.86
def kept_bg(r,g,b):
    h,l,s,c=info(r,g,b)
    return l<0.3 or is_accent(l,c)
def map_color(kind,r,g,b):
    """kind: text|bg|border ; returns (r,g,b) or None for keep"""
    h,l,s,c=info(r,g,b)
    if kind=='text':
        if c<0.12 and l>0.93: return None          # white-ish text: assume on colored bg
        if is_accent(l,c) or (c>=0.22 and l<0.28):
            nl=max(l,0.72); return mk(h,nl,s*0.9)   # brand/accent text -> lighter
        if l>0.93: return None
        nl=clamp(0.93-0.7*(l-0.1),0.45,0.95)
        return mk(h,nl,s*0.5)
    if kind=='bg':
        if kept_bg(r,g,b): return None
        return mk(h,0.085+(1-l)*0.6,s*0.6)
    if kind=='border':
        if is_accent(l,c) or l<0.3: return None
        if c>=0.15 and l>0.8: return mk(h,0.30+(1-l)*0.9,s*0.7)   # 연보라 등 색 있는 테두리
        return mk(h,0.15+(1-l)*0.7,s*0.5)
def conv(val,kind):
    def fh(m):
        r,g,b,a=parse_hex(m.group(1)); n=map_color(kind,r,g,b)
        return m.group(0) if n is None else to_hex(*n,a)
    def fr(m):
        r,g,b=[int(m.group(i))/255 for i in (1,2,3)]; n=map_color(kind,r,g,b)
        if n is None: return m.group(0)
        al=m.group(4); R,G,B=[round(x*255) for x in n]
        return f'rgba({R}, {G}, {B}, {al})' if al is not None else f'rgb({R}, {G}, {B})'
    return RGBA.sub(fr,HEX.sub(fh,val))
TEXT={'color','fill','stroke','caret-color','text-decoration-color','-webkit-text-fill-color'}
BG={'background','background-color','background-image'}
BORDER=re.compile(r'^(border(-(top|right|bottom|left))?(-color)?|outline(-color)?|border-(block|inline)(-[a-z]+)?-color)$')
def strip_comments(s): return re.sub(r'/\*.*?\*/','',s,flags=re.S)
def blocks(s):
    """yield (prelude, body) top-level; body raw"""
    i=0;n=len(s);out=[]
    while i<n:
        j=i
        while j<n and s[j] not in '{;': j+=1
        if j>=n: break
        if s[j]==';': i=j+1; continue
        pre=s[i:j].strip(); d=1;k=j+1
        while k<n and d:
            if s[k]=='{': d+=1
            elif s[k]=='}': d-=1
            k+=1
        out.append((pre,s[j+1:k-1])); i=k
    return out
def prefix_sel(sel):
    parts=[]
    depth=0;cur=''
    for ch in sel:
        if ch in '([': depth+=1
        if ch in ')]': depth-=1
        if ch==',' and depth==0: parts.append(cur);cur=''
        else: cur+=ch
    parts.append(cur); res=[]
    for p in parts:
        p=p.strip()
        if not p: continue
        if p.startswith(':root') or p=='html': res.append(P+p.replace(':root','',1) if p.startswith(':root') else P)
        elif p.startswith('html '): res.append(P+p[4:])
        elif p.startswith('body') or p=='*' or p.startswith('*'): res.append(P+' '+p)
        else: res.append(P+' '+p)
    return ',\n'.join(res)
def handle_rule(sel,body,stats):
    decls=[d.strip() for d in re.split(r';(?![^(]*\))',body) if d.strip()]
    parsed=[]
    for d in decls:
        if ':' not in d: continue
        k,v=d.split(':',1); parsed.append((k.strip().lower(),v.strip()))
    # does this rule paint a dark/accent background (kept)? then leave text/overlays alone
    bg_kept=False
    for k,v in parsed:
        if k in BG:
            for m in HEX.finditer(v):
                r,g,b,_=parse_hex(m.group(1))
                if kept_bg(r,g,b): bg_kept=True
            for m in RGBA.finditer(v):
                r,g,b=[int(m.group(i))/255 for i in (1,2,3)]
                a=float(m.group(4)) if m.group(4) else 1
                if a>=0.5 and kept_bg(r,g,b): bg_kept=True
    out=[]
    for k,v in parsed:
        kind=None
        if k in TEXT: kind='text'
        elif k in BG: kind='bg'
        elif BORDER.match(k): kind='border'
        if not kind: continue
        if kind=='text' and bg_kept: continue
        if bg_kept and kind=='bg' and RGBA.search(v) and not HEX.search(v) and 'gradient' not in v: continue
        nv=conv(v,kind)
        if nv!=v: out.append(f'  {k}: {nv};')
    if not out: return ''
    stats[0]+=1
    return prefix_sel(sel)+' {\n'+'\n'.join(out)+'\n}\n'
def walk(s,stats):
    res=''
    for pre,body in blocks(s):
        if pre.startswith('@media'):
            inner=walk(body,stats)
            if inner: res+=pre+' {\n'+inner+'}\n'
        elif pre.startswith('@'): continue   # keyframes, font-face, supports
        else: res+=handle_rule(pre,body,stats)
    return res
out=['/* 자동 생성 파일 — scripts/gen-dark-css.py 로 만든다. 직접 고치지 말 것. 다크모드는 라이트 CSS를\n   그대로 두고, html[data-theme="dark"] 아래에서 색만 덮어쓰는 방식이다. */\n']
total=0
for f in files:
    st=[0]
    css=walk(strip_comments(open(f,encoding='utf8').read()),st)
    if css: out.append(f'/* {os.path.relpath(f,SRC)} */\n'+css)
    total+=st[0]
base='''/* 기본 바탕/글자/폼 요소 */
html[data-theme="dark"] { color-scheme: dark; }
html[data-theme="dark"] body { background: #14110d; color: #f1ebdf; }
html[data-theme="dark"] input,
html[data-theme="dark"] textarea,
html[data-theme="dark"] select { color-scheme: dark; }
html[data-theme="dark"] ::placeholder { color: #8f8574; }
html[data-theme="dark"] .home-toggle-track.is-on { background: #7636f6; }
html[data-theme="dark"] .home-sidebar { background: #1d1915; border-right: 1px solid #3d362c; box-shadow: 6px 0 28px rgba(0, 0, 0, 0.55); }
/* 학습 스트릭 달력 — 칸 색/글씨 색이 JS 인라인 스타일이라 !important로 덮어쓴다(MyPage.jsx의 data-level) */
html[data-theme="dark"] .mypage-streak-cell[data-level="0"] { background: #2a251f !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="future"] { background: #1e1a16 !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="1"] { background: #3b2c68 !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="2"] { background: #5b3fb0 !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="3"] { background: #7348e0 !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="4"] { background: #8a54f2 !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="5"] { background: #a06bff !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="0"] .mypage-streak-cell-date { color: rgba(241, 235, 223, 0.5) !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="future"] .mypage-streak-cell-date { color: rgba(241, 235, 223, 0.28) !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="1"] .mypage-streak-cell-date,
html[data-theme="dark"] .mypage-streak-cell[data-level="2"] .mypage-streak-cell-date { color: rgba(255, 255, 255, 0.85) !important; }
html[data-theme="dark"] .mypage-streak-cell[data-level="3"] .mypage-streak-cell-date,
html[data-theme="dark"] .mypage-streak-cell[data-level="4"] .mypage-streak-cell-date,
html[data-theme="dark"] .mypage-streak-cell[data-level="5"] .mypage-streak-cell-date { color: #ffffff !important; }
html[data-theme="dark"] .mypage-streak-cell--today { box-shadow: inset 0 0 0 1.5px #c3adff; }
/* JSX에 직접 박힌 SVG 선/채움 색 */
html[data-theme="dark"] svg [stroke="#5b5346"], html[data-theme="dark"] svg[stroke="#5b5346"],
html[data-theme="dark"] svg [stroke="#6b5c46"], html[data-theme="dark"] svg[stroke="#6b5c46"] { stroke: #cfc5b3; }
html[data-theme="dark"] svg[stroke="#201a14"], html[data-theme="dark"] svg [stroke="#201a14"] { stroke: #f1ebdf; }
html[data-theme="dark"] svg[stroke="#a89c86"], html[data-theme="dark"] svg [stroke="#a89c86"],
html[data-theme="dark"] svg[stroke="#8a7f6e"], html[data-theme="dark"] svg [stroke="#8a7f6e"] { stroke: #9b917f; }
html[data-theme="dark"] svg[stroke="#7636f6"], html[data-theme="dark"] svg [stroke="#7636f6"],
html[data-theme="dark"] svg[stroke="#7636F6"], html[data-theme="dark"] svg [stroke="#7636F6"] { stroke: #a98bff; }
'''
open(os.path.join(SRC,'styles','dark.css'),'w',encoding='utf8',newline='\n').write(out[0]+base+'\n'+'\n'.join(out[1:]))
print('rules',total)
