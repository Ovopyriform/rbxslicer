;Home_Z
G90 			;Use X Y Z Absolute positioning
G0 B0			;ensure nozzle is closed
G91 			;Use relative positioning
G0 Z5			;Lift 5mm
G90 			;Back to absolute positioning
G28 Y			;Home Y
G0 Y105			;Position Y over the bed
T0				;Select Nozzle 0
G39				;Clear the bed levelling points
G28 Z			;Home Z
G0 Z10			;Move up 10mm
