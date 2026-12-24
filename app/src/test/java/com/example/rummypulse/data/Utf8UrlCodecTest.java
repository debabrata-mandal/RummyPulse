package com.example.rummypulse.data;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class Utf8UrlCodecTest {

    @Test
    public void encodeUsesUtf8FormEncoding() {
        assertEquals("%E2%82%B9+%26+%C3%A9%3D", Utf8UrlCodec.encode("₹ & é="));
    }

    @Test
    public void decodeTurnsPlusIntoSpaceAndPercentEscapesIntoUtf8() {
        assertEquals("₹ & é=", Utf8UrlCodec.decode("%E2%82%B9+%26+%C3%A9%3D"));
    }

    @Test
    public void roundTripPreservesReservedAndNonAsciiCharacters() {
        String original = "Debu/Lebu?game=AB12&name=দেবু+😀 %";

        assertEquals(original, Utf8UrlCodec.decode(Utf8UrlCodec.encode(original)));
    }
}
