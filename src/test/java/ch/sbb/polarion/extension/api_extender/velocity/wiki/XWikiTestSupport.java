package ch.sbb.polarion.extension.api_extender.velocity.wiki;

import com.xpn.xwiki.api.spi.IXWikiIntegrationLoggerFacade;
import com.xpn.xwiki.api.spi.provider.XWikiFacadeProvider;
import lombok.experimental.UtilityClass;

import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.mock;

/**
 * Polarion sets the xwiki facades at startup. The xwiki classes read the logger facade in their static
 * initializers, so a unit test sets a stub before it touches them.
 */
@UtilityClass
class XWikiTestSupport {

    void installLoggerFacade() {
        if (XWikiFacadeProvider.loggerFacade == null) {
            XWikiFacadeProvider.loggerFacade = mock(IXWikiIntegrationLoggerFacade.class, RETURNS_DEEP_STUBS);
        }
    }
}
