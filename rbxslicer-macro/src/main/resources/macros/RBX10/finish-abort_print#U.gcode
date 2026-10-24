;Finish-Abort_Print
M104 S0 T0		;Nozzle Heater Off
M140 S0			;Bed Heater Off
M106			;Fan on full
G0 B0			;Close Nozzle
G91				;Relative positioning
G0 Z5			;Move up 5mm
G90 			;Absolute positioning
G0 X5			;Move to front corner

;Open Door
G37 S			;Unlock door
G91				;Relative positioning
G0 Y-10			;Move bed back 10mm so the door can close
G90 			;Absolute positioning

;Every thing off
M170 S0			;Ambient control off
M107			;Fan off
M128			;Head Light off

M84				;Motors off
