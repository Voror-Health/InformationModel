package org.endeavourhealth.im.models;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.endeavourhealth.im.models.mapping.MapColumnValueRequest;
import org.endeavourhealth.im.models.mapping.MapRequest;
import org.endeavourhealth.im.models.mapping.MapValueRequest;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Pins the JSON names the IM API and IMClient agree on (the capitalised {@code @JsonProperty} names and the numeric
 * {@code Status}), so a change to a model class that would break the wire format between them fails here.
 */
class WireFormatTest {

    private static final ObjectMapper JSON = new ObjectMapper();

    @Test
    void mapRequestUsesTheCapitalisedNames() throws Exception {
        MapRequest request = new MapRequest().setMapColumnValueRequest(new MapColumnValueRequest()
                .setProvider("CM_Org_Barts").setSystem("CM_Sys_Cerner")
                .setSchema("CDS").setTable("emergency").setColumn("department_type")
                .setValue(new MapValueRequest().setScheme("CM_DiscoveryCode").setCode("01").setTerm("Type 1")));

        JsonNode json = JSON.readTree(JSON.writeValueAsString(request));
        JsonNode column = json.get("MapColumnValueRequest");
        assertNotNull(column, json.toString());
        assertEquals("CM_Org_Barts", column.get("Provider").asText());
        assertEquals("CM_Sys_Cerner", column.get("System").asText());
        assertEquals("CDS", column.get("Schema").asText());
        assertEquals("emergency", column.get("Table").asText());
        assertEquals("department_type", column.get("Column").asText());
        assertEquals("CM_DiscoveryCode", column.get("Value").get("CodeScheme").asText());
        assertEquals("01", column.get("Value").get("Value").asText());
        assertEquals("Type 1", column.get("Value").get("Term").asText());

        MapRequest back = JSON.readValue(json.toString(), MapRequest.class);
        assertEquals("01", back.getMapColumnValueRequest().getValue().getCode());
        assertNull(back.getMapColumnRequest());
    }

    @Test
    void statusIsItsNumber() throws Exception {
        assertEquals("2", JSON.writeValueAsString(Status.ACTIVE));
        assertEquals(Status.DEPRECATED, JSON.readValue("3", Status.class));
        assertEquals(Status.DRAFT, Status.byValue((byte) 0));
    }
}
