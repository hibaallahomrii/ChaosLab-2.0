package chaoslab.udp;

import chaoslab.model.HeartbeatMessage;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class HeartbeatCodecTest {

    @Test
    void encodeAndDecodeRoundTripWithPid() {
        HeartbeatMessage original = new HeartbeatMessage("Node-3", 42L, 1700000000123L, 9876L);
        byte[] encoded = HeartbeatCodec.encode(original);
        HeartbeatMessage decoded = HeartbeatCodec.decode(encoded, encoded.length);

        assertEquals("Node-3", decoded.getNodeId());
        assertEquals(42L, decoded.getSequenceNumber());
        assertEquals(1700000000123L, decoded.getTimestampMillis());
        assertEquals(9876L, decoded.getPid());
    }

    @Test
    void decodeWithoutPidDefaultsToMinusOne() {
        byte[] raw = "HB|Node-1|7|1700000000000".getBytes(StandardCharsets.UTF_8);
        HeartbeatMessage decoded = HeartbeatCodec.decode(raw, raw.length);

        assertEquals("Node-1", decoded.getNodeId());
        assertEquals(7L, decoded.getSequenceNumber());
        assertEquals(-1L, decoded.getPid());
    }

    @Test
    void decodeRejectsInvalidPayload() {
        byte[] invalid = "BAD|Node-1|1".getBytes(StandardCharsets.UTF_8);
        assertThrows(IllegalArgumentException.class, () -> HeartbeatCodec.decode(invalid, invalid.length));
    }
}
