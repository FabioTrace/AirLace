package br.app.wifilivresp;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Extract the exact configuration assignment, including nested JSON and strings. */
final class PortalJson {
    private static final Pattern ASSIGNMENT=Pattern.compile("\\bvar\\s+portal_login_page_config\\s*=\\s*");
    private PortalJson(){}
    static String extract(String html){
        if(html==null)return null;
        Matcher m=ASSIGNMENT.matcher(html);
        if(!m.find())return null;
        int start=m.end(),depth=0;
        if(start>=html.length()||html.charAt(start)!='{')return null;
        boolean quoted=false,escaped=false;
        for(int i=start;i<html.length();i++){
            char c=html.charAt(i);
            if(quoted){
                if(escaped)escaped=false;
                else if(c=='\\')escaped=true;
                else if(c=='"')quoted=false;
            }else if(c=='"')quoted=true;
            else if(c=='{')depth++;
            else if(c=='}'&&--depth==0)return html.substring(start,i+1);
        }
        return null;
    }
}
