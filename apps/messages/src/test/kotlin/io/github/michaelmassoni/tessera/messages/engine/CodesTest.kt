package io.github.michaelmassoni.tessera.messages.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CodesTest {
    @Test fun `finds common code texts`() {
        assertEquals("482913", Codes.find("Your verification code is 482913"))
        assertEquals("482913", Codes.find("482913 is your security code. Don't share it."))
        assertEquals("123456", Codes.find("G-123456 is your Google verification code."))
        assertEquals("7719", Codes.find("Your PIN: 7719"))
        assertEquals("123456", Codes.find("Use 123 456 to sign in to your account"))
        assertEquals("123456", Codes.find("Your one-time code: 123-456"))
        assertEquals("A7K29Q", Codes.find("Your login code is A7K29Q"))
        assertEquals("55120", Codes.find("[Bank] OTP 55120 for your payment of \$42.50 at Woolworths. Valid for 10 min."))
    }

    @Test fun `ignores texts without a code`() {
        assertNull(Codes.find("See you at 7:30 tonight"))
        assertNull(Codes.find("Your bill of \$1,234.56 is due 20/12/2026"))
        assertNull(Codes.find("Call us on 1800 123 456 for help"))
        assertNull(Codes.find("Meet at 1234 Smith Street"))
        assertNull(Codes.find("Your parcel 9988776655 is on its way"))
        assertNull(Codes.find("Confirm you got the tickets"))
    }

    @Test fun `prefers the code to a year or a nearby number`() {
        assertEquals("830215", Codes.find("Since 2019 we've kept you safe. Your verification code is 830215"))
        assertEquals("4821", Codes.find("Your code is 4821. It expires in 10 minutes."))
    }
}
