package org.glukopapa.v4.lite.m01;

import android.content.ActivityNotFoundException;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Set;

/** Background-thread client for read-only fact summaries. Trust is supplied by local pairing, never by the reply. */
final class WorkingJournalClient {
    record Endpoint(String authority,String packageName,String certSha256) {
        Endpoint {
            if (authority==null || !authority.matches("[a-z0-9.]{1,128}") ||
                packageName==null || !packageName.matches("[A-Za-z0-9_.]{1,128}") ||
                certSha256==null || !certSha256.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid endpoint");
        }
    }
    record Row(String id, Instant occurred, Kind kind, Amendment amendment) {}
    enum Amendment { NOT_REPORTED, ORIGINAL, AMENDED }
    enum Kind { MEAL, INJECTION }
    enum State { OK, DENIED, RESTART, UNAVAILABLE }
    record Page(State state,List<Row> rows,String next,String changeTag) {
        Page(State state,List<Row> rows,String next){this(state,rows,next,null);}
        Page { rows=List.copyOf(rows); }
        static Page empty(State state) { return new Page(state,List.of(),null); }
    }

    static Page read(Context context,Endpoint target,String profile,Instant from,Instant to,int limit,String cursor) {
        return request(context,target,profile,from,to,limit,cursor,false).page();
    }

    record Totals(boolean tooMany,int meals,String carbs,String protein,String fat,String energy,
                  int missingCarbs,int missingProtein,int missingFat,int missingEnergy) {}
    record View(Page page,Totals totals) {
        static View empty(State state) { return new View(Page.empty(state),null); }
    }

    static View firstWithNutrition(Context context,Endpoint target,String profile,Instant from,Instant to,int limit) {
        var result=request(context,target,profile,from,to,limit,null,true);
        // Earlier CORE responds DENIED to the unknown method. Normal reads remain available;
        // fallback must never display a cached or guessed aggregate.
        return result.page().state()==State.DENIED
            ? new View(read(context,target,profile,from,to,limit,null),null) : result;
    }

    private static View request(Context context,Endpoint target,String profile,Instant from,Instant to,int limit,
            String cursor,boolean withNutrition) {
        if (target==null || profile==null || !profile.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}") ||
            from==null || to==null || !from.isBefore(to) || limit<1 || limit>50 || !token(cursor))
            return View.empty(State.UNAVAILABLE);
        try {
            if (!trusted(context.getPackageManager(),target)) return View.empty(State.DENIED);
            Uri uri=new Uri.Builder().scheme("content").authority(target.authority()).build();
            try (var client=context.getContentResolver().acquireUnstableContentProviderClient(uri)) {
                if (client==null) return View.empty(State.UNAVAILABLE);
                if (!trusted(context.getPackageManager(),target)) return View.empty(State.DENIED);
                var request=new Bundle();
                request.putInt("api",1);
                request.putString("profile",profile);
                request.putString("from",from.toString());
                request.putString("to",to.toString());
                request.putInt("limit",limit);
                request.putBoolean("rowAmendment",true);
                if(isWorkCore(target)) request.putBoolean("wantChangeTag",true);
                if (cursor!=null) request.putString("cursor",cursor);
                var result=client.call(withNutrition?"readPageWithNutrition.v1":"readPage.v1",null,request);
                if (!trusted(context.getPackageManager(),target)) return View.empty(State.DENIED);
                var page=decode(result,from,to,limit,cursor);
                Totals totals=withNutrition && page.state()==State.OK ? decodeNutrition(result.getBundle("nutrition")) : null;
                return new View(page,totals);
            }
        } catch (SecurityException e) {
            return View.empty(State.DENIED);
        } catch (android.os.RemoteException | android.os.BadParcelableException | IllegalArgumentException e) {
            return View.empty(State.UNAVAILABLE);
        }
    }

    enum Change { UNCHANGED, CHANGED, DENIED, UNAVAILABLE }
    static Change checkSnapshot(Context context,Endpoint target,String profile,String tag) {
        if(!isWorkCore(target) || profile==null || !profile.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}")
            || tag==null || !tag.matches("[0-9a-f]{64}"))return Change.UNAVAILABLE;
        var pm=context.getPackageManager();
        try {
            if(!trusted(pm,target))return Change.DENIED;
            var uri=new Uri.Builder().scheme("content").authority(target.authority()).build();
            try(var client=context.getContentResolver().acquireUnstableContentProviderClient(uri)){
                if(client==null)return Change.UNAVAILABLE;
                if(!trusted(pm,target))return Change.DENIED;
                var request=new Bundle();
                request.putInt("api",1);
                request.putString("profile",profile);
                request.putString("changeTag",tag);
                var result=client.call("checkSnapshot.v1",null,request);
                if(!trusted(pm,target))return Change.DENIED;
                if(result==null || !result.keySet().equals(Set.of("code")))return Change.UNAVAILABLE;
                return switch(result.getString("code","")){
                    case "UNCHANGED" -> Change.UNCHANGED;
                    case "CHANGED" -> Change.CHANGED;
                    case "DENIED" -> Change.DENIED;
                    default -> Change.UNAVAILABLE;
                };
            }
        } catch(SecurityException unavailable){return Change.DENIED;}
        catch(android.os.RemoteException | android.os.BadParcelableException | IllegalArgumentException unavailable){
            return Change.UNAVAILABLE;
        }
    }

    static Totals decodeNutrition(Bundle b) {
        if (b==null) return null;
        try {
            Object limit=b.get("tooMany");
            if (!(limit instanceof Boolean limited)) return null;
            if (limited) return b.keySet().equals(Set.of("tooMany")) ? new Totals(true,0,null,null,null,null,0,0,0,0) : null;
            if (!b.keySet().equals(Set.of("tooMany","meals","totals","missing")) ||
                    !(b.get("meals") instanceof Integer meals) || meals<0 || meals>500) return null;
            var totals=b.getStringArray("totals");
            var missing=b.getIntArray("missing");
            if (totals==null || totals.length!=4 || missing==null || missing.length!=4) return null;
            for (int i=0;i<4;i++) {
                String t=totals[i];
                if (missing[i]<0 || missing[i]>meals || (missing[i]>0)!=(t==null) ||
                        (t!=null && (t.length()>40 || !t.matches("[0-9]+(?:[.][0-9]+)?")))) return null;
            }
            return new Totals(false,meals,totals[0],totals[1],totals[2],totals[3],
                missing[0],missing[1],missing[2],missing[3]);
        } catch (IllegalArgumentException | ClassCastException | android.os.BadParcelableException e) {
            return null;
        }
    }

    static boolean isWorkCore(Endpoint endpoint) {
        return endpoint!=null && "org.glukopapa.v4.lite.core".equals(endpoint.packageName());
    }

    static boolean openCoreHome(Context context,Endpoint target) {
        if (!isWorkCore(target)) return false;
        var component=new ComponentName(target.packageName(),"org.glukopapa.v4.lite.working.WorkCoreActivity");
        var pm=context.getPackageManager();
        try {
            if (!trusted(pm,target)) return false;
            var screen=pm.getActivityInfo(component,PackageManager.ComponentInfoFlags.of(0));
            if (!component.getPackageName().equals(screen.packageName) || !component.getClassName().equals(screen.name)
                || !screen.enabled || !screen.exported || screen.targetActivity!=null || screen.applicationInfo==null || !screen.applicationInfo.enabled
                || !trusted(pm,target)) return false;
            // Home navigation only: no profile, fact, permissions, or other extras.
            context.startActivity(new Intent(Intent.ACTION_MAIN).setComponent(component));
            return true;
        } catch (PackageManager.NameNotFoundException | ActivityNotFoundException | SecurityException ex) {
            return false;
        }
    }

    private static ComponentName exactDetailComponent(Context context,Endpoint target) {
        if(!isWorkCore(target))return null;
        var pm=context.getPackageManager();
        var component=new ComponentName(target.packageName(),"org.glukopapa.v4.lite.working.WorkJournalLinkActivity");
        try {
            if(!trusted(pm,target))return null;
            var info=pm.getActivityInfo(component,PackageManager.ComponentInfoFlags.of(0));
            var core=pm.getApplicationInfo(target.packageName(),PackageManager.ApplicationInfoFlags.of(0));
            if(!component.getPackageName().equals(info.packageName) || !component.getClassName().equals(info.name)
                || !info.enabled || !info.exported || info.targetActivity!=null || info.applicationInfo==null
                || !info.applicationInfo.enabled || core.uid!=info.applicationInfo.uid)return null;
            var peers=pm.getPackagesForUid(core.uid);
            return peers!=null && peers.length==1 && target.packageName().equals(peers[0]) && trusted(pm,target)
                ?component:null;
        }catch(PackageManager.NameNotFoundException|RuntimeException denied){return null;}
    }

    static boolean hasExactDetail(Context context,Endpoint target){return exactDetailComponent(context,target)!=null;}
    static boolean openExactDetail(android.app.Activity activity,Endpoint target,String factId) {
        if(factId==null || !factId.matches("[a-f0-9]{8}(-[a-f0-9]{4}){3}-[a-f0-9]{12}"))return false;
        var component=exactDetailComponent(activity,target);
        if(component==null)return false;
        try {
            var options=android.app.ActivityOptions.makeBasic();
            options.setShareIdentityEnabled(true);
            activity.startActivityForResult(new Intent("org.glukopapa.v4.lite.core.OPEN_EXACT_JOURNAL")
                .setComponent(component).putExtra("journalFactId",factId),501,options.toBundle());
            return true;
        }catch(RuntimeException denied){return false;}
    }

    private static boolean trusted(PackageManager pm,Endpoint e) {
        try {
            var provider=pm.resolveContentProvider(e.authority(),PackageManager.ComponentInfoFlags.of(0));
            if (provider==null || !e.packageName().equals(provider.packageName) ||
                !e.authority().equals(provider.authority) || !provider.enabled || !provider.exported ||
                provider.grantUriPermissions || provider.applicationInfo==null || !provider.applicationInfo.enabled)
                return false;
            var pkg=pm.getPackageInfo(e.packageName(),PackageManager.PackageInfoFlags.of(PackageManager.GET_SIGNING_CERTIFICATES));
            if (pkg.applicationInfo==null || pkg.signingInfo==null || pkg.applicationInfo.uid!=provider.applicationInfo.uid)
                return false;
            var signers=pkg.signingInfo.getApkContentsSigners();
            return signers!=null && signers.length==1 && e.certSha256().equals(HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(signers[0].toByteArray())));
        } catch (PackageManager.NameNotFoundException | java.security.NoSuchAlgorithmException ex) {
            return false;
        }
    }

    static Page decode(Bundle result,Instant from,Instant to,int limit,String previousCursor) {
        if (result==null) return Page.empty(State.UNAVAILABLE);
        try {
            String code=result.getString("code","");
            if (!"OK".equals(code)) return Page.empty(switch(code) {
                case "DENIED" -> State.DENIED;
                case "RESTART" -> State.RESTART;
                default -> State.UNAVAILABLE;
            });
            String[] ids=result.getStringArray("ids"), stamps=result.getStringArray("occurred"),
                kinds=result.getStringArray("kind");
            String next=result.getString("next");
            boolean reported=result.containsKey("amended");
            boolean[] amended=reported?result.getBooleanArray("amended"):null;
            // A V2 projection can skip raw rows and still advance an opaque cursor.
            if (ids==null || stamps==null || kinds==null || ids.length!=stamps.length || ids.length!=kinds.length ||
                (reported && (amended==null || amended.length!=ids.length)) ||
                ids.length>limit || !token(next) || (next!=null && next.equals(previousCursor)))
                return Page.empty(State.UNAVAILABLE);
            var rows=new ArrayList<Row>();
            var seen=new HashSet<String>();
            for (int i=0;i<ids.length;i++) {
                String id=ids[i], stamp=stamps[i];
                if (id==null || !id.matches("[A-Za-z0-9._:-]{1,128}") || !seen.add(id) ||
                    stamp==null || stamp.length()>35 || kinds[i]==null) return Page.empty(State.UNAVAILABLE);
                var at=Instant.parse(stamp);
                if (at.isBefore(from) || !at.isBefore(to)) return Page.empty(State.UNAVAILABLE);
                if (!rows.isEmpty()) {
                    var last=rows.get(rows.size()-1);
                    if (last.occurred().isAfter(at) || (last.occurred().equals(at) && last.id().compareTo(id)>=0))
                        return Page.empty(State.UNAVAILABLE);
                }
                var amendment=!reported?Amendment.NOT_REPORTED:amended[i]?Amendment.AMENDED:Amendment.ORIGINAL;
                rows.add(new Row(id,at,Kind.valueOf(kinds[i]),amendment));
            }
            String changeTag=result.getString("changeTag");
            if(result.containsKey("changeTag") && (changeTag==null || !changeTag.matches("[0-9a-f]{64}")))
                return Page.empty(State.UNAVAILABLE);
            return new Page(State.OK,rows,next,changeTag);
        } catch (java.time.DateTimeException | IllegalArgumentException | ClassCastException | android.os.BadParcelableException ex) {
            return Page.empty(State.UNAVAILABLE);
        }
    }

    private static boolean token(String value) { return value==null || value.matches("[0-9a-f]{48}"); }
}
