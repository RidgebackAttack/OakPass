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

# Karte im sicheren Bereich (66 dp Mitte), Krone als Emblem, Eichel unten rechts
card = rrect(28, 36, 52, 36, 6)
s = 30 / w
cap, nut = acorn(72, 64, 1.25)
fg = [
    ('fill', '#E6EEE7', card),
    ('fill', '#2F5D43', canopy(s, 39, 39.5)),
    ('0.9', '#CFE3D3', links(s, 39, 39.5)),
    ('fill', '#E6EEE7', nodes_path(s, 39, 39.5, 1.1)),
    ('fill', '#B9CDB9', rrect(34, 64, 22, 2.4, 1.2)),
    ('fill', '#6B4423', cap),
    ('fill', '#A86A35', nut),
]
open(ROOT + '/ic_launcher_foreground.xml', 'w').write(vec(fg))
open(ROOT + '/ic_launcher_background.xml', 'w').write(vec([('fill', '#1F3A2E', 'M0,0h108v108h-108Z')]))
# Monochrom und Benachrichtigung: Kartenumriss plus Krone (keine Überlagerung, damit nichts ausgespart wird)
open(ROOT + '/ic_launcher_monochrome.xml', 'w').write(vec([
    ('3', '#FFFFFF', rrect(29.5, 37.5, 49, 33, 5)),
    ('fill', '#FFFFFF', canopy(s, 39, 41)),
]))
open(ROOT + '/ic_notification.xml', 'w').write(vec([
    ('2', '#FFFFFF', rrect(3, 5, 18, 14, 2.5)),
    ('fill', '#FFFFFF', canopy(10.5 / w, 6.75, 7.5)),
], 24))
print('ok')
