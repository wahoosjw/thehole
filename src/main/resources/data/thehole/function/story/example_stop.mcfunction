# Runs when the hole stops at the example stage (hole_stage/example.json).
# It runs at the centre of the hole's opening, so ~ ~ ~ is the hole and @a[distance=..100] is everyone near it.
# Test it any time with /function thehole:story/example_stop
tellraw @a {"text":"The ground goes quiet...","color":"gray","italic":true}
title @a times 10 60 20
title @a subtitle {"text":"The hole has stopped growing. For now.","color":"gray"}
title @a title {"text":"Silence","color":"dark_red"}
playsound minecraft:ambient.cave ambient @a ~ ~ ~ 4 0.6
