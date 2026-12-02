import { createClient } from '@supabase/supabase-js';
import { supabasePublicConfig } from './supabase-public';
const url = import.meta.env.VITE_SUPABASE_URL || supabasePublicConfig.url;
const key = import.meta.env.VITE_SUPABASE_ANON_KEY || supabasePublicConfig.anonKey;
export const isSupabaseConfigured = Boolean(url && key && !url.includes('your-project'));
export const supabase = createClient(url || 'https://placeholder.supabase.co', key || 'placeholder-anon-key');
