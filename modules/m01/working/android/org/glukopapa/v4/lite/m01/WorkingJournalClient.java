package org.glukopapa.v4.lite.m01;

import android.content.Context;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Bundle;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;

/** Background-thread client for read-only fact summaries. Trust is supplied by local pairing, never by the reply. */
final class WorkingJournalClient {
    record Endpoint(String authority,String packageName,String certSha256) {
        Endpoint {
            if (authority==null || !authority.matches("[a-z0-9.]{1,128}") ||
                packageName==null || !packageName.matches("[A-Za-z0-9_.]{1,128}") ||
                certSha256==null || !certSha256.matches("[a-f0-9]{64}")) throw new IllegalArgumentException("Invalid endpoint");
        }
    }
    record Row(String id, Instant occurred, Kind kind) {}
    enum Kind { MEAL, INJECTION }
    enum State { OK, DENIED, RESTART, UNAVAILABLE }
    record Page(State state,List<Row> rows,String next) {
        Page { rows=List.copyOf(rows); }
        static Page empty(State state) { return new Page(state,List.of(),null); }
    }

    static Page read(Context context,Endpoint target,String profile,Instant from,Instant to,int limit,String cursor) {
        if (target==null || profile==null || !profile.matches("[A-Za-z0-9][A-Za-z0-9._:-]{0,127}") ||
            from==null || to==null || !from.isBefore(to) || limit<1 || limit>50 || !token(cursor))
            return Page.empty(State.UNAVAILABLE);
        try {
            if (!trusted(context.getPackageManager(),target)) return Page.empty(State.DENIED);
            Uri uri=new Uri.Builder().scheme("content").authority(target.authority()).build();
            try (var client=context.getContentResolver().acquireUnstableContentProviderClient(uri)) {
                if (client==null) return Page.empty(State.UNAVAILABLE);
                if (!trusted(context.getPackageManager(),target)) return Page.empty(State.DENIED);
                var request=new Bundle();
                request.putInt("api",1);
                request.putString("profile",profile);
                request.putString("from",from.toString());
                request.putString("to",to.toString());
                request.putInt("limit",limit);
                if (cursor!=null) request.putString("cursor",cursor);
                var result=client.call("readPage.v1",null,request);
                if (!trusted(context.getPackageManager(),target)) return Page.empty(State.DENIED);
                return decode(result,from,to,limit,cursor);
            }
        } catch (SecurityException e) {
            return Page.empty(State.DENIED);
        } catch (android.os.RemoteException | android.os.BadParcelableException | IllegalArgumentException e) {
            return Page.empty(State.UNAVAILABLE);
        }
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
            if (ids==null || stamps==null || kinds==null || ids.length!=stamps.length || ids.length!=kinds.length ||
                ids.length>limit || !token(next) || (next!=null && (ids.length!=limit || next.equals(previousCursor))))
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
                rows.add(new Row(id,at,Kind.valueOf(kinds[i])));
            }
            return new Page(State.OK,rows,next);
        } catch (java.time.DateTimeException | IllegalArgumentException | ClassCastException | android.os.BadParcelableException ex) {
            return Page.empty(State.UNAVAILABLE);
        }
    }

    private static boolean token(String value) { return value==null || value.matches("[0-9a-f]{48}"); }
}
