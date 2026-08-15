M83					;Set Extruder to Relative moves
M140 E				;Set post layer 1 target from reel.
M139 E				;Set & heat first layer Bed temp.
M170 E				;Set Ambient temp.

Macro:home_all_axis_in_sequence

M190 T P43			;Wait for right time to start heating nozzles; 43 secs allowance for short purges + level gantry + bed
M103 T				;Set & heat first layer nozzle temp.
T1
M109				;Wait for Nozzle to get to temp.

Macro:level_gantry_2-points

Macro:7_point_bed_probing-set_washout

Macro:short_purge

G0 X150 Y105 Z5		;Centre head and prime
M190				;Wait for bed to reach target temp (a precaution - it should have got there by now)
G1 E3 F500			;Prime
M129				;Head LED on
