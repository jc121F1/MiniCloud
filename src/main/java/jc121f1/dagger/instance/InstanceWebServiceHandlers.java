package jc121f1.dagger.instance;

import jc121f1.wbs.handlers.RootHandler;
import jc121f1.wbs.handlers.instance.InstanceHandlers;

public interface InstanceWebServiceHandlers {
    RootHandler rootHandler();

    InstanceHandlers instanceHandlers();

}
