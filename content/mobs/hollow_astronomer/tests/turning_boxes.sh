# How far each hitbox is from its part, with the boxes on the limbs themselves (box_check, a test copy of the mob).
# needs the box_check mob, the caster with boxes on its own limbs: copy tests/box_check/ to content/mobs/, load it with the pack loop, and remove it after
# usage: turning_boxes.sh <label>   needs AstroBot online and box_check synced
python rcon.py "ie validate box_check" "gamemode creative AstroBot" "tp AstroBot 5000 150 4988" >/dev/null; sleep 3
I=$(python rcon.py "ie spawn box_check world 5000 150 5000 180 --no-ai" | grep -o '"id":"[0-9a-f]*"' | cut -d'"' -f4); sleep 3
(echo "#### $1"; for a in "call_vexes cast_summon" "star_bolts cast_bolt" "staff_sweep staff_sweep"; do echo "== $a"; python live_boxes.py $I $a; sleep 3; done) 2>&1 | grep -v '^IE'
python rcon.py "ie remove $I" "kill @e[type=vex]" >/dev/null
