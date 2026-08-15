M129			;Head LED on

G39				;Clear the bed levelling points

Macro:home_all_axis_in_sequence

Macro:level_gantry_2-points

G37 S			;Unlock door
M128			;Head Light off
M84				;Motors off
