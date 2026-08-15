M129			;Head LED on

Macro:home_all_axis_in_sequence

Macro:level_gantry_2-points

; Z Speed Test
G0 X105 Y75
G28 Z
G0 Z100
G0 Z10
G28 Z
G0 Z5

Macro:level_gantry_2-points

G37 S			;Unlock door
M128			;Head Light off
M84				;Motors off
