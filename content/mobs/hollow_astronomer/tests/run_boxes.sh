python rcon.py "ie validate hollow_astronomer" "tp AstroBot 5000 150 4988" "tp Doom_950 5000 152 4990 0 10"; sleep 3
python rcon.py "ie spawn hollow_astronomer world 5000 150 5000 180 --no-ai" | grep -o '"id":"[0-9a-f]*"' | cut -d'"' -f4 > iid.tmp; I=$(cat iid.tmp); sleep 2
(for a in "star_bolts cast_bolt" "call_vexes cast_summon" "staff_sweep staff_sweep"; do echo "== $a"; python live_boxes.py $I $a; sleep 3; done; echo "== idle"; python live_boxes.py $I - idle) | tee live_boxes.txt
