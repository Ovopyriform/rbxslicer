M83					;Set Extruder to Relative moves

Macro:home_all_axis_in_sequence

M190 S				;Wait for right time to start heating nozzle
M109				;wait to get to nozzle temp

Macro:level_gantry_2-points

Macro:7_point_bed_probing-set_washout

G0 E-25				;Retract

M129				;Head LED on
M106				;Fan on

G0 X20 Y20
G36 E1500 F1200 	;Un-Park
Macro:purge_t0
G0 X20 Y24
Macro:purge_t0
G0 X20 Y28
Macro:purge_t0
G0 X20 Y32
Macro:purge_t0
G0 X20 Y36
Macro:purge_t0

Macro:finish-abort_print
