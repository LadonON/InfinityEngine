"""The look review: shape only is rendered by a second process, then the dim star, the lit star and its 8 frames."""
import sys
import model as M
from shots import OUT, closeup
from render import strip
spec = "-20,62,9,15,-15"
dim, lit = closeup(M.build_parts(), spec), closeup(M.build_parts({"lit": True}), spec)
small = []
for k in range(M.STAR_FRAMES):
    M.REST["star_lit"] = M.star_parts(M.CYAN, True, k)
    small.append(closeup(M.build_parts({"lit": True}), "-20,64,9,9,-15", (200, 200)))
strip([dim, lit]).save(OUT / "v3_star.png"); strip(small).save(OUT / "v3_star_frames.png")
