package org.rbxslicer.printer.protocol.json;

import com.fasterxml.jackson.annotation.JsonTypeInfo.Id;
import com.fasterxml.jackson.databind.DatabindContext;
import com.fasterxml.jackson.databind.JavaType;
import com.fasterxml.jackson.databind.jsontype.impl.TypeIdResolverBase;

/**
 * Jackson {@link com.fasterxml.jackson.databind.jsontype.TypeIdResolver} that maps between
 * rbxslicer concrete packet classes and the legacy celtech FQCN used as the {@code @class}
 * property on the Robox Root wire format.
 *
 * <p>Applied via mixin in {@link CeltechCommandCodec} — not annotated on the packet base
 * classes directly, so the serial path and any non-Root JSON paths are unaffected.
 *
 * <p>Mapping data lives in {@link CeltechPacketRegistry}. Unknown FQCNs on read or unknown
 * classes on write produce a clear {@code IllegalArgumentException} from the registry.
 *
 * @see CeltechPacketRegistry
 * @see CeltechCommandCodec
 */
public final class CeltechPacketTypeIdResolver extends TypeIdResolverBase
{
	private final CeltechPacketRegistry registry = CeltechPacketRegistry.get();

	@Override
	public String idFromValue(Object value)
	{
		return registry.toCeltechFqcn(value.getClass());
	}

	@Override
	public String idFromValueAndType(Object value, Class<?> suggestedType)
	{
		return idFromValue(value);
	}

	@Override
	public JavaType typeFromId(DatabindContext context, String id)
	{
		return context.constructType(registry.toClass(id));
	}

	@Override
	public Id getMechanism()
	{
		return Id.CUSTOM;
	}
}
