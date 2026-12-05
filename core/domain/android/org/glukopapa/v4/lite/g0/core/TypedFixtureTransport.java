package org.glukopapa.v4.lite.g0.core;

import org.glukopapa.v4.lite.core.FactService;
import org.glukopapa.v4.lite.wire.FactWire;

/** Internal debug-only transport adapter. Never exported; caller context must be supplied by trusted CORE. */
final class TypedFixtureTransport {
    private final FactService service;
    TypedFixtureTransport(FactService service){this.service=java.util.Objects.requireNonNull(service);}
    byte[] exchange(FactService.Caller caller,byte[] bytes){
        FactWire.Request request;
        try{request=FactWire.decodeRequest(bytes);}
        catch(IllegalArgumentException e){return FactWire.encodeResponse(new FactWire.Error(FactWire.Code.INVALID_INPUT));}
        FactService.Response result;
        if(request instanceof FactWire.Submit s){
            FactService.Payload payload;
            if(s.payload() instanceof FactWire.MealData m)payload=new FactService.MealInput(m.meal(),m.declaredTotals());
            else if(s.payload() instanceof FactWire.InjectionData i)payload=new FactService.InjectionInput(i.injection());
            else return FactWire.encodeResponse(new FactWire.Error(FactWire.Code.INVALID_INPUT));
            result=service.submit(caller,new FactService.Submit(s.requestId(),s.profile(),s.epoch(),s.occurred(),s.confirmed(),payload));
        }else if(request instanceof FactWire.Lookup l){
            result=service.lookup(caller,new FactService.Lookup(l.requestId(),l.profile(),l.epoch()));
        }else return FactWire.encodeResponse(new FactWire.Error(FactWire.Code.INVALID_INPUT));
        if(result instanceof FactService.Committed c)return FactWire.encodeResponse(new FactWire.Committed(c.receipt(),c.revision()));
        if(result instanceof FactService.Error e)return FactWire.encodeResponse(new FactWire.Error(FactWire.Code.valueOf(e.outcome().name())));
        return FactWire.encodeResponse(new FactWire.Error(FactWire.Code.UNKNOWN_OUTCOME));
    }
}
