package dev.jason.gboardpatches.extension.clipboard.links;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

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

    @Test
    public void unwrapsReportedSamsungAdClick() {
        assertEquals("https://shop.samsung.com/br/desconto-samsung?keepLink=true",
                ClipboardLinkCleaner.clean("https://www.google.com/aclk?sa=L&gclid=teste&adurl="
                        + "https%3A%2F%2Fshop.samsung.com%2Fbr%2Fdesconto-samsung%3Futm_source%3Dgoogle%26keepLink%3Dtrue"));
    }

    @Test
    public void unwrapsDoublyEncodedAndNonTrailingDestination() {
        assertEquals("https://shop.samsung.com/br?k=1", ClipboardLinkCleaner.clean(
                "https://www.google.com/aclk?sa=L&adurl=https%253A%252F%252Fshop.samsung.com%252Fbr%253Futm_source%253Dgoogle%2526k%253D1&ved=0"));
        assertEquals("https://shop.samsung.com/a?k=1", ClipboardLinkCleaner.clean(
                "https://www.google.com/aclk?adurl=https%3A%2F%2Fshop.samsung.com%2Fa%3Futm_source%3Dx%26k%3D1&sa=L&gclid=1"));
    }

    @Test
    public void directPasteGuardOnlyDeclinesCleanableClips() {
        assertTrue(ClipboardLinks.hasCleanForm("https://example.com/p?utm_source=x&id=1"));
        org.junit.Assert.assertFalse(ClipboardLinks.hasCleanForm("https://example.com/p?id=1"));
        org.junit.Assert.assertFalse(ClipboardLinks.hasCleanForm("texto comum sem link"));
        org.junit.Assert.assertFalse(ClipboardLinks.hasCleanForm(null));
        // A stock "no" stays "no": the guard never enables the direct route.
        org.junit.Assert.assertFalse(ClipboardLinks.directPasteAllowed(new Object(), false));
    }
}
