package com.campus.paper.web;
import static org.junit.jupiter.api.Assertions.*;
import org.junit.jupiter.api.Test;
class AccountPasswordTest {
    @Test void roundTrip(){
        String s=java.util.UUID.randomUUID().toString();
        String a=AccountPassword.create(s),b=AccountPassword.create(s);
        assertNotEquals(a,b);
        assertTrue(AccountPassword.matches(s,a));
        assertFalse(AccountPassword.matches(s+"x",a));
        assertFalse(AccountPassword.matches(s,null));
    }
    @Test void shortInput(){assertThrows(IllegalArgumentException.class,()->AccountPassword.create("short"));}
}
