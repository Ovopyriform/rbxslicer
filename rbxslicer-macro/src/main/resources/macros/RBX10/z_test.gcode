M129			;Head LED on

Macro:home_all_axis_in_sequence

Macro:level_gantry_2-points

; Z Speed Test
G0 X150 Y105
G28 Z
G0 Z400
G0 Z10
G28 Z
G0 Z5

Macro:level_gantry_2-points

G37 S			;Unlock door
M128			;Head Light off
M84				;Motors off
