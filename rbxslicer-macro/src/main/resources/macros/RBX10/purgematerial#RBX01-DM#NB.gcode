M83					;Set Extruder to Relative moves

Macro:home_all_axis_in_sequence

M190 S T			;wait to get to Bed temp
M109				;wait to get to nozzle temp

Macro:level_gantry_2-points

Macro:7_point_bed_probing-set_washout

M129				;Head LED on
M106				;Fan on

G36 E1500 F400		;Un-Park
G36 D1500 F400 		;Un-Park

;Prime
G1 E3 D3 F500

G0 X20 Y20
Macro:purge_t0
G0 Y24
Macro:purge_t1
G0 Y28
Macro:purge_t0
G0 Y32
Macro:purge_t1
G0 Y36
Macro:purge_t0
G0 Y40
Macro:purge_t1
G0 Y44
Macro:purge_t0
G0 Y48
Macro:purge_t1
G0 Y52
Macro:purge_t0
G0 Y56
Macro:purge_t1

Macro:finish-abort_print
