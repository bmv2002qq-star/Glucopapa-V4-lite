package org.glukopapa.v4.lite.plate;

import java.math.BigDecimal;
import java.util.*;
import org.glukopapa.v4.lite.plate.PortionLedger.*;

/** In-memory manual catalog, no bundled food data and no clinical recommendations.
 * Each instance belongs to one profile. Persistence and authenticated profile selection are separate.
 */
public final class ManualCatalog {
    public record ManualEntry(String displayName,String declaredSource,Unit basis,
                              String carbs,String protein,String fat,String kcal) {
        public ManualEntry {
            displayName=label(displayName,120);declaredSource=label(declaredSource,230);
            Objects.requireNonNull(basis);
        }
    }
    public record Version(String profile,String id,long revision,String displayName,
                          String declaredSource,Product product) {}
    private record Key(String id,long revision) {}
    private final String profile;
    private final Map<String,Version> current=new HashMap<>();
    private final Map<Key,Version> history=new HashMap<>();
    private final Set<String> hidden=new HashSet<>();
    public ManualCatalog(String profile){this.profile=identifier(profile);}
    private static String identifier(String s){
        if(s==null||!s.matches("[A-Za-z0-9_-]{1,100}"))throw new IllegalArgumentException("Invalid identifier");
        return s;
    }
    private static String label(String s,int max){
        if(s==null)throw new IllegalArgumentException("Explicit text required");
        s=s.strip();
        if(s.isBlank()||s.length()>max||s.codePoints().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid text");
        return s;
    }
    /** Blank is unknown, not zero. A dot or comma is an explicit decimal separator; no grouping. */
    public static BigDecimal parseNutrient(String raw){
        if(raw==null||raw.isBlank())return null;
        String s=raw.strip();
        if(!s.matches("[0-9]{1,7}(?:[.,][0-9]{1,6})?"))throw new IllegalArgumentException("Invalid decimal");
        BigDecimal n=new BigDecimal(s.replace(',','.'));
        if(n.compareTo(new BigDecimal("1000000"))>0)throw new IllegalArgumentException("Number format limit");
        return n;
    }
    public static Version materializeVersion(String profile,String id,long revision,ManualEntry e){
        identifier(profile);identifier(id);
        Objects.requireNonNull(e);
        if(revision<1||revision>9007199254740991L)throw new IllegalStateException("Revision limit");
        var n=new Nutrients(parseNutrient(e.carbs()),parseNutrient(e.protein()),parseNutrient(e.fat()),parseNutrient(e.kcal()));
        // The text is user-declared provenance, not a verified composition database.
        var product=new Product(id,"manual-v"+revision,"USER_ENTERED:"+e.declaredSource(),e.basis(),n);
        return new Version(profile,id,revision,e.displayName(),e.declaredSource(),product);
    }
    public synchronized Version create(String id,ManualEntry e){
        identifier(id);
        if(current.containsKey(id))throw new IllegalStateException("Product ID already exists");
        Version v=materializeVersion(profile,id,1,e);current.put(id,v);history.put(new Key(id,1),v);return v;
    }
    public synchronized Version edit(String id,long expectedRevision,ManualEntry e){
        Version prior=requireCurrent(id,expectedRevision);
        if(hidden.contains(id))throw new IllegalStateException("Product hidden");
        Version v=materializeVersion(profile,id,Math.addExact(prior.revision(),1),e);
        current.put(id,v);history.put(new Key(id,v.revision()),v);return v;
    }
    private Version requireCurrent(String id,long expected){
        identifier(id);Version v=current.get(id);
        if(v==null||v.revision()!=expected)throw new IllegalStateException("Stale product version");
        return v;
    }
    public synchronized void hide(String id,long expected){requireCurrent(id,expected);hidden.add(id);}
    public synchronized void show(String id,long expected){requireCurrent(id,expected);hidden.remove(id);}
    public synchronized Optional<Version> visible(String id){
        identifier(id);return hidden.contains(id)?Optional.empty():Optional.ofNullable(current.get(id));
    }
    public synchronized Optional<Version> exact(String id,long revision){
        identifier(id);return Optional.ofNullable(history.get(new Key(id,revision)));
    }
    public synchronized List<Version> visibleList(){
        return current.values().stream().filter(x->!hidden.contains(x.id()))
            .sorted(Comparator.comparing(Version::displayName).thenComparing(Version::id)).toList();
    }
}
