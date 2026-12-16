package dev.jason.gboardpatches.extension.clipboard.links;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ClipboardLinkCleanerTest {
    @Test public void youtubeSiAndUtmAreRemoved() {
        assertEquals("https://youtu.be/abc123",
                ClipboardLinkCleaner.clean("https://youtu.be/abc123?si=Teste&utm_source=teste"));
    }

    @Test public void siIsKeptOutsideYoutube() {
        assertEquals("https://example.com/?si=abc&token=preservar",
                ClipboardLinkCleaner.clean("https://example.com/?si=abc&token=preservar&utm_source=teste"));
    }

    @Test public void googleAdClickUnwrapsToCleanedDestination() {
        String in = "https://www.google.com/aclk?sa=l&ai=xyz&gclid=g1&adurl=https://shop.example.com/br/oferta?keepLink=true&cid=7&utm_medium=cpc&gclid=g2";
        assertEquals("https://shop.example.com/br/oferta?keepLink=true&cid=7", ClipboardLinkCleaner.clean(in));
    }

    @Test public void encodedAdurlIsDecodedOnce() {
        String in = "https://www.google.com/aclk?sa=l&adurl=https%3A%2F%2Fshop.example.com%2Fp%3Fid%3D1%26utm_source%3Dx";
        assertEquals("https://shop.example.com/p?id=1", ClipboardLinkCleaner.clean(in));
    }

    @Test public void nonHttpOrSameHostDestinationIsNotUnwrapped() {
        String in = "https://www.google.com/aclk?adurl=javascript:alert(1)&gclid=1";
        assertEquals("https://www.google.com/aclk?adurl=javascript:alert(1)", ClipboardLinkCleaner.clean(in));
    }

    @Test public void plainTextIsUntouched() {
        assertEquals("compre aqui https://x.com/?utm_source=a", ClipboardLinkCleaner.clean("compre aqui https://x.com/?utm_source=a"));
    }
}
