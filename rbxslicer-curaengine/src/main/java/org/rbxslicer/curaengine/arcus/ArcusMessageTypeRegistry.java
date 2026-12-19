package org.rbxslicer.curaengine.arcus;

import java.util.HashMap;
import java.util.Map;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.Parser;

import cura.proto.Cura;

/**
 * Maps Arcus wire type ids (see {@link ArcusWireProtocol#typeId}) to the Cura.proto message type
 * they identify, mirroring libArcus's {@code MessageTypeStore}. Any message that can appear as a
 * top-level frame on the wire — sent or received — must be registered here before it can be
 * decoded; this registers the same set CuraEngine's own {@code ArcusCommunication::connect()}
 * registers on its side (see this module's CLAUDE.md for the citation), plus {@code InitialExtruder}
 * (sent by the engine without registering it) and {@code SliceUUID} for completeness even though
 * the connect-mode code path never sends one.
 */
final class ArcusMessageTypeRegistry
{
	private final Map<Integer, Parser<? extends Message>> parsersByTypeId = new HashMap<>();

	ArcusMessageTypeRegistry()
	{
		register(Cura.Slice.getDefaultInstance());
		register(Cura.Layer.getDefaultInstance());
		register(Cura.LayerOptimized.getDefaultInstance());
		register(Cura.Progress.getDefaultInstance());
		register(Cura.GCodeLayer.getDefaultInstance());
		register(Cura.PrintTimeMaterialEstimates.getDefaultInstance());
		register(Cura.SettingList.getDefaultInstance());
		register(Cura.InitialExtruder.getDefaultInstance());
		register(Cura.SlicingFinished.getDefaultInstance());
		register(Cura.SettingExtruder.getDefaultInstance());
		register(Cura.SliceUUID.getDefaultInstance());
	}

	private void register(Message defaultInstance)
	{
		parsersByTypeId.put(ArcusWireProtocol.typeIdFor(defaultInstance), defaultInstance.getParserForType());
	}

	boolean hasType(int typeId)
	{
		return parsersByTypeId.containsKey(typeId);
	}

	Message parse(int typeId, byte[] data) throws InvalidProtocolBufferException
	{
		Parser<? extends Message> parser = parsersByTypeId.get(typeId);
		if (parser == null)
		{
			throw new IllegalArgumentException("unregistered Arcus message type id " + typeId);
		}
		return parser.parseFrom(data);
	}
}
