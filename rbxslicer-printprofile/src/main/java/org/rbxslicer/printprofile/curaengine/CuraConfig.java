package org.rbxslicer.printprofile.curaengine;

import java.util.List;
import java.util.Map;

/**
 * The flat Cura setting maps {@link CuraConfigEmitter} produces from a resolved {@link
 * org.rbxslicer.printprofile.RbxPrintProfile} — one global map plus one map per extruder, ready
 * for whatever eventually plays the role legacy's {@code Cura4PlusConfigConvertor} did (injecting
 * values into a copy of {@code fdmprinter.def.json}/{@code fdmextruder.def.json} before invoking
 * CuraEngine).
 */
public record CuraConfig(Map<String, Object> global, List<Map<String, Object>> perExtruder)
{
}
