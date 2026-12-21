import model as M
from render import shot, strip
from shots import OUT, BG
v = {"pitch": 12, "scale": 18, "target": (0, 0, 0)}
strip([shot([M.moved(p, M.rot_matrix(0, 0, k * 45), (0, 0, 0)) for p in M.bolt_parts(k)], 25, (220, 220), v, shadow=False, bg=BG) for k in range(8)]).save(OUT / "star_bolt.png")
