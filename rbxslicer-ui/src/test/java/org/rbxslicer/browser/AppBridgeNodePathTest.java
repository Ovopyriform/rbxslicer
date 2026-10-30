package org.rbxslicer.browser;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

/**
 * How {@link AppBridge#nodePath} reads the {@code path} of a model edit and the {@code indices} of a
 * group request: an array of integers, empty when absent — and {@code null}, which the handler turns
 * into a 400, for anything else, so a malformed request can't be taken for "the whole model".
 */
class AppBridgeNodePathTest
{
	private static final ObjectMapper MAPPER = new ObjectMapper();

	private static JsonNode field(String json, String name) throws Exception
	{
		return MAPPER.readTree(json).path(name);
	}

	@Test
	void anAbsentOrNullPathIsEmpty_meaningTheWholeModel() throws Exception
	{
		assertThat(AppBridge.nodePath(field("{}", "path"))).isEmpty();
		assertThat(AppBridge.nodePath(field("{\"path\":null}", "path"))).isEmpty();
	}

	@Test
	void anArrayOfIntegersIsReadInOrder_includingTheFirstPart() throws Exception
	{
		assertThat(AppBridge.nodePath(field("{\"path\":[0]}", "path"))).isEqualTo(List.of(0));
		assertThat(AppBridge.nodePath(field("{\"path\":[2,0,1]}", "path"))).isEqualTo(List.of(2, 0, 1));
		assertThat(AppBridge.nodePath(field("{\"path\":[]}", "path"))).isEmpty();
	}

	@Test
	void anythingElseIsRefused() throws Exception
	{
		assertThat(AppBridge.nodePath(field("{\"path\":3}", "path"))).isNull();
		assertThat(AppBridge.nodePath(field("{\"path\":\"0\"}", "path"))).isNull();
		assertThat(AppBridge.nodePath(field("{\"path\":[0,\"1\"]}", "path"))).isNull();
		assertThat(AppBridge.nodePath(field("{\"path\":[0,1.5]}", "path"))).isNull();
		assertThat(AppBridge.nodePath(field("{\"path\":[[0]]}", "path"))).isNull();
	}
}
