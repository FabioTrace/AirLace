package br.app.wifilivresp;
import org.junit.Test;
import static org.junit.Assert.*;
import java.util.Collections;
public class PortalRecipeTest {
    private static final String URL="https://portal.example.com/login";
    private static String html(String token,String action){return "<html><body>Guest access<form method='post' action='"+action+"'><input type='hidden' name='csrf' value='"+token+"'><label for='id'>Email</label><input id='id' type='email' name='email'><button type='submit'>Connect</button></form></body></html>";}
    @Test public void freshHiddenFieldsAndStableRecipe() throws Exception{
        PortalRecipe a=PortalRecipe.parse(URL,html("one","/auth"));
        PortalRecipe b=PortalRecipe.parse(URL,html("two","/auth"));
        assertTrue(b.matches(a.origin,a.pagePath,a.actionPath,a.fingerprint));
        assertEquals("two",b.submission(Collections.singletonMap("email","guest@example.test")).get("csrf"));
        assertFalse(PortalRecipe.parse(URL,html("two","/changed")).matches(a.origin,a.pagePath,a.actionPath,a.fingerprint));
        assertFalse(PortalRecipe.parse(URL,html("two","/auth").replace("Guest access","New conditions")).matches(a.origin,a.pagePath,a.actionPath,a.fingerprint));
    }
    @Test public void rejectsCrossOriginAndUnsupported() throws Exception{
        for(String form:new String[]{html("a","https://other.example.com/auth"),html("a","http://portal.example.com/auth"),html("a","/auth?x=1"),
                html("a","/auth").replace("type='email'","type='checkbox'"), html("a","/auth").replace("Guest access","SMS verification code"),
                html("a","/auth").replace("<form","<form onsubmit='return true;'")}) {
            try {PortalRecipe.parse(URL,form);fail("Unsupported portal accepted");}catch(IllegalArgumentException expected){}
        }
    }
}
