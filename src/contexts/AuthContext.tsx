import { createContext, useContext, useEffect, useState } from 'react';
import type { Session, User } from '@supabase/supabase-js';
import { supabase, isSupabaseConfigured } from '../lib/supabase';
import type { Profile } from '../types';
type AuthState = { session: Session | null; user: User | null; profile: Profile | null; loading: boolean; refreshProfile: () => Promise<void> };
const Ctx = createContext<AuthState>({ session:null,user:null,profile:null,loading:true,refreshProfile:async()=>{} });
export const useAuth = () => useContext(Ctx);
export function AuthProvider({children}:{children:React.ReactNode}) {
 const [session,setSession]=useState<Session|null>(null),[profile,setProfile]=useState<Profile|null>(null),[loading,setLoading]=useState(true);
 const refreshProfile=async()=>{ if(!isSupabaseConfigured) return; const {data:{session:s}}=await supabase.auth.getSession(); setSession(s); if(s){const {data}=await supabase.from('profiles').select('*').eq('id',s.user.id).maybeSingle();setProfile(data as Profile|null)}else setProfile(null); };
 useEffect(()=>{ if(!isSupabaseConfigured){setLoading(false);return} supabase.auth.getSession().then(async({data})=>{setSession(data.session);if(data.session){const {data:p}=await supabase.from('profiles').select('*').eq('id',data.session.user.id).maybeSingle();setProfile(p as Profile|null)}setLoading(false)});const {data:{subscription}}=supabase.auth.onAuthStateChange((_e,s)=>{setSession(s);if(!s)setProfile(null);else queueMicrotask(()=>void refreshProfile())});return()=>subscription.unsubscribe() },[]);
 return <Ctx.Provider value={{session,user:session?.user??null,profile,loading,refreshProfile}}>{children}</Ctx.Provider>;
}
