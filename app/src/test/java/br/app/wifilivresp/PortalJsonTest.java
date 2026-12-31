package br.app.wifilivresp;
import org.junit.Test;
import static org.junit.Assert.*;
public class PortalJsonTest {
    @Test public void nestedAndQuoted(){
        String json="{\"page\":{\"a\":1},\"s\":\"}{\"}";
        assertEquals(json,PortalJson.extract("var portal_login_page_config = "+json+"; other()"));
    }
    @Test public void rejectsMissingOrIncomplete(){
        assertNull(PortalJson.extract("portal_login_page_config ; {\"a\":1}"));
        assertNull(PortalJson.extract("var portal_login_page_config = {\"a\":1"));
        assertNull(PortalJson.extract(null));
    }
}
