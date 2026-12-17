package org.glukopapa.v4.lite.working;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.Objects;
import java.util.UUID;

/** Isolated candidate for read-only Q17 review metadata. Never contains fact-write permission. */
final class SessionReviewStore {
    private static final Object LOCK=new Object();
    private static final String KEY="review-v1";
    private final SharedPreferences preferences;

    record Plan(String profile,long epoch,long revision,String digest) {
        Plan {
            if(profile==null||!profile.matches("[A-Za-z0-9._:-]{1,128}")||epoch<0||revision<1
                ||digest==null||!digest.matches("[0-9a-f]{64}"))throw new IllegalArgumentException("Invalid plan");
        }
    }
    record Review(Plan plan,UUID session,UUID request) {
        Review { Objects.requireNonNull(plan);Objects.requireNonNull(session);Objects.requireNonNull(request); }
    }
    SessionReviewStore(Context ctx){
        preferences=ctx.getApplicationContext().getSharedPreferences("q17-review-metadata",Context.MODE_PRIVATE);
    }
    private Review read(){
        String raw=preferences.getString(KEY,null);
        if(raw==null)return null;
        if(raw.length()>320)throw new IllegalStateException("Invalid session metadata");
        String[] fields=raw.split("[|]",-1);
        if(fields.length!=7||!fields[0].equals("1"))throw new IllegalStateException("Invalid session metadata");
        Review review=new Review(new Plan(fields[1],Long.parseLong(fields[2]),Long.parseLong(fields[3]),fields[4]),
            UUID.fromString(fields[5]),UUID.fromString(fields[6]));
        if(!encode(review).equals(raw))throw new IllegalStateException("Noncanonical session metadata");
        return review;
    }
    private static String encode(Review r){
        Plan p=r.plan();
        return String.join("|","1",p.profile(),Long.toString(p.epoch()),Long.toString(p.revision()),p.digest(),
            r.session().toString(),r.request().toString());
    }
    /** Call only after explicit action and verification against the current CORE plan. */
    Review beginVerified(Plan plan){
        Objects.requireNonNull(plan);
        synchronized(LOCK){
            Review existing=read();
            if(existing!=null){
                Plan earlier=existing.plan();
                if(earlier.equals(plan))return existing;
                if(!earlier.profile().equals(plan.profile())||plan.epoch()<earlier.epoch()
                    ||(plan.epoch()==earlier.epoch()&&plan.revision()<=earlier.revision()))return null;
            }
            Review created=new Review(plan,UUID.randomUUID(),UUID.randomUUID());
            if(!preferences.edit().putString(KEY,encode(created)).commit())throw new IllegalStateException("Review not saved");
            return created;
        }
    }
    /** Opening older state is not a new action and is never authority to write a fact. */
    Review reopen(Plan current){
        synchronized(LOCK){
            Review saved=read();
            return saved!=null&&saved.plan().equals(current)?saved:null;
        }
    }
    boolean cancel(Review expected){
        Objects.requireNonNull(expected);
        synchronized(LOCK){
            Review existing=read();
            if(existing==null||!expected.equals(existing))return false;
            if(!preferences.edit().remove(KEY).commit())throw new IllegalStateException("Cancellation not saved");
            return true;
        }
    }
}
