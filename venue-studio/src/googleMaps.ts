let loading: Promise<any> | null = null;

export function loadGoogleMaps(apiKey: string): Promise<any> {
  if (!apiKey) return Promise.reject(new Error('Add VITE_GOOGLE_MAPS_API_KEY to .env.local, then rebuild.'));
  if ((window as any).google?.maps?.Map) return Promise.resolve((window as any).google.maps);
  if (loading) return loading;
  loading = new Promise((resolve, reject) => {
    const callback = '__valiThunaiMapsReady';
    const timeout = window.setTimeout(() => { delete (window as any)[callback]; reject(new Error('Google Maps did not load. Check the API key, enabled APIs, billing, and browser restrictions.')); }, 20000);
    (window as any)[callback] = () => { window.clearTimeout(timeout); delete (window as any)[callback]; resolve((window as any).google.maps); };
    const script = document.createElement('script');
    script.src = `https://maps.googleapis.com/maps/api/js?key=${encodeURIComponent(apiKey)}&v=weekly&libraries=places&loading=async&callback=${callback}`;
    script.async = true;
    script.onerror = () => { window.clearTimeout(timeout); delete (window as any)[callback]; loading = null; reject(new Error('Could not load Google Maps. Check network and API key restrictions.')); };
    document.head.append(script);
  });
  return loading;
}
