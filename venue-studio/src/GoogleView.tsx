import {useEffect, useRef, useState} from 'react';
import {Collection, Point} from './domain';
import {loadGoogleMaps} from './googleMaps';

export type MapView = 'map'|'satellite'|'3d';
type Props={data:Collection;view:MapView;onPlace:(point:Point,name:string)=>void;onError:(message:string)=>void;onSelect:(id:string)=>void};
const key=import.meta.env.VITE_GOOGLE_MAPS_API_KEY||'';
const mapId=import.meta.env.VITE_GOOGLE_MAP_ID||'';

export function GoogleView({data,view,onPlace,onError,onSelect}:Props){
  const element=useRef<HTMLDivElement>(null),search=useRef<HTMLDivElement>(null),map=useRef<any>(null),maps=useRef<any>(null),shapes=useRef<any[]>([]);
  const callbacks=useRef({onPlace,onError,onSelect}); callbacks.current={onPlace,onError,onSelect};
  const [ready,setReady]=useState(false);
  useEffect(()=>{if(!element.current)return;let disposed=false;loadGoogleMaps(key).then(async g=>{
    if(disposed||!element.current)return;
    maps.current=g;
    const options:any={center:{lat:10.9412,lng:76.9008},zoom:17,mapTypeId:'roadmap',disableDefaultUI:true,zoomControl:true,streetViewControl:true,fullscreenControl:true,gestureHandling:'greedy'};
    if(mapId)options.mapId=mapId;
    const instance=new g.Map(element.current,options); map.current=instance;setReady(true);
    const {PlaceAutocompleteElement}=await g.importLibrary('places');
    if(disposed||!search.current)return;
    const widget=new PlaceAutocompleteElement({});widget.placeholder='Search places and addresses';
    widget.addEventListener('gmp-select',async(event:any)=>{try{const place=event.placePrediction.toPlace();await place.fetchFields({fields:['displayName','formattedAddress','location','viewport']});if(place.viewport)instance.fitBounds(place.viewport);else if(place.location){instance.panTo(place.location);instance.setZoom(18)}if(place.location)callbacks.current.onPlace([place.location.lng(),place.location.lat()],place.displayName||place.formattedAddress||'Selected place')}catch(e){callbacks.current.onError(String(e))}});
    search.current.replaceChildren(widget);
  }).catch(e=>callbacks.current.onError(e.message||String(e)));
  return()=>{disposed=true;shapes.current.forEach(s=>s.setMap(null));shapes.current=[];map.current=null;if(search.current)search.current.replaceChildren()};},[]);
  useEffect(()=>{if(!map.current)return;map.current.setMapTypeId(view==='satellite'?'satellite':view==='3d'?'hybrid':'roadmap');map.current.setTilt(view==='3d'&&mapId?55:0);map.current.setHeading(view==='3d'&&mapId?25:0);},[view,ready]);
  useEffect(()=>{const g=maps.current,m=map.current;if(!g||!m)return;shapes.current.forEach(s=>s.setMap(null));shapes.current=[];for(const f of data.features){let overlay:any;const geometry=f.geometry;if(geometry.type==='Point'){const [lng,lat]=geometry.coordinates as Point;overlay=new g.Marker({map:m,position:{lat,lng},title:f.properties.name,icon:{path:g.SymbolPath.CIRCLE,scale:8,fillColor:'#0e7490',fillOpacity:1,strokeColor:'#fff',strokeWeight:2}})}else{const coords=(geometry.type==='Polygon'?geometry.coordinates[0]:geometry.coordinates) as Point[];const path=coords.map(([lng,lat])=>({lat,lng}));overlay=geometry.type==='Polygon'?new g.Polygon({map:m,paths:path,strokeColor:'#0e7490',strokeWeight:3,fillColor:'#7dd3fc',fillOpacity:.35}):new g.Polyline({map:m,path,strokeColor:'#0e7490',strokeWeight:5})}overlay.addListener('click',()=>callbacks.current.onSelect(f.id));shapes.current.push(overlay)}},[data,ready]);
  return <><div ref={element} className="google-map"/><div className="google-search" ref={search}/>{!key&&<div className="map-error">Add VITE_GOOGLE_MAPS_API_KEY to .env, then rebuild.</div>}{view==='3d'&&!mapId&&<div className="map-hint">Add VITE_GOOGLE_MAP_ID for tilted 3D; showing hybrid imagery.</div>}</>;
}
