# Erzeugt die Vektor-Icons (Launcher, monochrom, Benachrichtigung) aus der OakTrails-Krone.
import os
ROOT = os.path.dirname(os.path.abspath(__file__)) + '/../../app/src/main/res/drawable'
circles = [(330,300,62),(400,250,78),(482,268,70),(542,314,52),(452,330,60),(370,334,55)]
rect = (296,300,286,66,33)
nodes = [(352,304,8),(410,246,9),(478,282,8),(530,322,7),(452,334,8)]
x0, y0, w = 268, 172, 326

def tf(s, ox, oy):
    return lambda x, y: ((x - x0) * s + ox, (y - y0) * s + oy)

def circ(cx, cy, r):
    return f"M{cx-r:.2f},{cy:.2f}a{r:.2f},{r:.2f} 0 1,0 {2*r:.2f},0a{r:.2f},{r:.2f} 0 1,0 {-2*r:.2f},0Z"

def canopy(s, ox, oy):
    t = tf(s, ox, oy)
    d = ''.join(circ(*t(cx, cy), r * s) for cx, cy, r in circles)
    rx, ry = t(rect[0], rect[1]); rw, rh, rr = rect[2]*s, rect[3]*s, rect[4]*s
    d += "|" + f"M{rx+rr:.2f},{ry:.2f}h{rw-2*rr:.2f}a{rr:.2f},{rr:.2f} 0 0,1 0,{rh:.2f}h{-(rw-2*rr):.2f}a{rr:.2f},{rr:.2f} 0 0,1 0,{-rh:.2f}Z"
    return d

def nodes_path(s, ox, oy, scale_r=1.0):
    t = tf(s, ox, oy)
    return ''.join(circ(*t(cx, cy), r * s * scale_r) for cx, cy, r in nodes)

def links(s, ox, oy):
    t = tf(s, ox, oy)
    pts = [t(352,304), t(410,246), t(478,282), t(530,322), t(452,334), t(352,304)]
    d = 'M' + 'L'.join(f"{x:.2f},{y:.2f}" for x, y in pts)
    a, b = t(410,246), t(452,334)
    return d + f"M{a[0]:.2f},{a[1]:.2f}L{b[0]:.2f},{b[1]:.2f}"

def rrect(x, y, w, h, r):
    return f"M{x+r},{y}h{w-2*r}a{r},{r} 0 0,1 {r},{r}v{h-2*r}a{r},{r} 0 0,1 {-r},{r}h{-(w-2*r)}a{r},{r} 0 0,1 {-r},{-r}v{-(h-2*r)}a{r},{r} 0 0,1 {r},{-r}Z"

def acorn(ox, oy, k):
    cap = f"M{ox-5.5*k:.2f},{oy:.2f}C{ox-5.5*k:.2f},{oy-3.5*k:.2f} {ox+5.5*k:.2f},{oy-3.5*k:.2f} {ox+5.5*k:.2f},{oy:.2f}L{ox+5.5*k:.2f},{oy+0.6*k:.2f}L{ox-5.5*k:.2f},{oy+0.6*k:.2f}Z"
    nut = f"M{ox-4.5*k:.2f},{oy+0.6*k:.2f}L{ox+4.5*k:.2f},{oy+0.6*k:.2f}C{ox+4.5*k:.2f},{oy+5.5*k:.2f} {ox+2.5*k:.2f},{oy+8.5*k:.2f} {ox:.2f},{oy+9*k:.2f}C{ox-2.5*k:.2f},{oy+8.5*k:.2f} {ox-4.5*k:.2f},{oy+5.5*k:.2f} {ox-4.5*k:.2f},{oy+0.6*k:.2f}Z"
    stem = f"M{ox-0.6*k:.2f},{oy-2.6*k:.2f}h{1.2*k:.2f}v-{2*k:.2f}h-{1.2*k:.2f}Z"
    return cap + stem, nut

def vec(paths, size=108):
    # Teilflächen ("|") als eigene Pfade, damit sich Überlappungen nicht gegenseitig aufheben
    paths = [(k, c, part) for k, c, d in paths for part in d.split('|')]
    body = '\n'.join(f'    <path android:fillColor="{c}" android:pathData="{d}"/>' if kind == 'fill' else
                     f'    <path android:strokeColor="{c}" android:strokeWidth="{kind}" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{d}"/>'
                     for kind, c, d in paths)
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Erzeugt von tools/icon/make_icon.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp" android:height="{size}dp"
    android:viewportWidth="{size}" android:viewportHeight="{size}">
{body}
</vector>
'''

# Motiv „Geldbörse“: zwei Karten schauen oben heraus, vorn die Krone als Prägung, Lasche mit Knopf
def rotated(paths, deg, px, py):
    return ('group', deg, px, py, paths)

def vec2(items, size=108, scale=1.0):
    """Wie vec(), versteht aber zusätzlich gedrehte Gruppen; scale verkleinert alles um die Mitte."""
    def one(k, c, d):
        if k == 'fill':
            return f'<path android:fillColor="{c}" android:pathData="{d}"/>'
        if k.startswith('alpha'):
            return f'<path android:fillColor="{c}" android:fillAlpha="{k[5:]}" android:pathData="{d}"/>'
        return f'<path android:strokeColor="{c}" android:strokeWidth="{k}" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{d}"/>'
    out = []
    for it in items:
        if it[0] == 'group':
            _, deg, px, py, paths = it
            inner = '\n'.join('        ' + one(k, c, part) for k, c, d in paths for part in d.split('|'))
            out.append(f'    <group android:rotation="{deg}" android:pivotX="{px}" android:pivotY="{py}">\n{inner}\n    </group>')
        else:
            k, c, d = it
            out += ['    ' + one(k, c, part) for part in d.split('|')]
    body = '\n'.join(out)
    if scale != 1.0:
        c = size / 2
        body = (f'    <group android:scaleX="{scale}" android:scaleY="{scale}" android:pivotX="{c}" android:pivotY="{c}">\n'
                + body + '\n    </group>')
    return f'''<?xml version="1.0" encoding="utf-8"?>
<!-- Erzeugt von tools/icon/make_icon.py -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{size}dp" android:height="{size}dp"
    android:viewportWidth="{size}" android:viewportHeight="{size}">
{body}
</vector>
'''

def circle(cx, cy, r):
    return circ(cx, cy, r)

s_crown = 26 / w
fg = [
    rotated([('fill', '#CFE3D3', rrect(33, 30, 40, 26, 4))], -8, 50, 44),
    rotated([('fill', '#E6EEE7', rrect(37, 32, 40, 26, 4))], 6, 58, 44),
    ('fill', '#A86A35', rrect(27, 45, 54, 33, 7)),
    ('fill', '#8F5A2C', 'M27,52h54v4h-54Z'),
    ('fill', '#6B4423', canopy(s_crown, 41, 57.5)),
    ('fill', '#6B4423', rrect(66, 49, 18, 11, 5.5)),
    ('fill', '#F2C46B', circle(76.5, 54.5, 2.6)),
]
# Leicht verkleinert, damit auch runde Masken nichts abschneiden
open(ROOT + '/ic_launcher_foreground.xml', 'w').write(vec2(fg, scale=0.9))
open(ROOT + '/ic_launcher_background.xml', 'w').write(vec([('fill', '#1F3A2E', 'M0,0h108v108h-108Z')]))
# Einfarbig (Android-Designs): Karten halb durchsichtig, Börse voll
open(ROOT + '/ic_launcher_monochrome.xml', 'w').write(vec2([
    rotated([('alpha0.55', '#FFFFFF', rrect(33, 30, 40, 26, 4))], -8, 50, 44),
    rotated([('alpha0.75', '#FFFFFF', rrect(37, 32, 40, 26, 4))], 6, 58, 44),
    ('fill', '#FFFFFF', rrect(27, 45, 54, 33, 7)),
    ('fill', '#FFFFFF', rrect(66, 49, 18, 11, 5.5)),
], scale=0.9))
# Benachrichtigung (24 dp): Umriss einer Karte hinter gefüllter Börse
open(ROOT + '/ic_notification.xml', 'w').write(vec2([
    rotated([('1.6', '#FFFFFF', rrect(6.5, 4.5, 11, 8, 1.5))], 6, 12, 8.5),
    ('fill', '#FFFFFF', rrect(3, 10, 18, 11, 2.5)),
    ('fill', '#FFFFFF', rrect(15, 12.5, 7, 5, 2.5)),
], 24))
print('ok')
