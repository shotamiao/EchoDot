// SPDX-License-Identifier: GPL-3.0-only
// Modified for EchoDot, 2026-12-29. Java port of WHPH deduplicateSessions
// by Ahmet Cetinkaya and contributors. See THIRD_PARTY.md and licenses/whph.txt.
package me.echodot.presence;

import java.util.*;

final class UsageSpan {
    final long start,end;
    UsageSpan(long start,long end){this.start=start;this.end=end;}

    // Use zero tolerance so a lock or another app's short visit is never filled in.
    static List<UsageSpan> merge(List<UsageSpan> sessions){
        if(sessions.isEmpty())return Collections.emptyList();
        List<UsageSpan> sorted=new ArrayList<>(sessions);
        sorted.sort(Comparator.comparingLong(s->s.start));
        List<UsageSpan> merged=new ArrayList<>();
        UsageSpan current=sorted.get(0);
        for(int i=1;i<sorted.size();i++){
            UsageSpan next=sorted.get(i);
            if(next.start<=current.end){
                if(next.end>current.end)current=new UsageSpan(current.start,next.end);
            }else{
                merged.add(current);
                current=next;
            }
        }
        merged.add(current);
        return merged;
    }
}
