M83					;Set Extruder to Relative moves
M139				;Set & heat first layer Bed temp.
M170				;Set Ambient temp.

Macro:home_all_axis_in_sequence

M190 S T P43		;Wait for right time to start heating nozzles; 43 secs allowance for short purges + level gantry + bed
M103				;Set & heat first layer nozzle temp.

T0
M109				;Wait for Nozzle to get to temp.
T1
M109				;Wait for Nozzle to get to temp.

Macro:level_gantry_2-points

Macro:7_point_bed_probing-set_washout

Macro:short_purge#RBX01-DM#N0

Macro:short_purge#RBX01-DM#N1

G0 X150 Y105 Z5		;Centre head and prime
M190				;Wait for bed to reach target temp (a precaution - it should have got there by now)
G1 E3 D3 F500		;Prime
M129				;Head LED on
