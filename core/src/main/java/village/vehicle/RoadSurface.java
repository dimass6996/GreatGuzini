package village.vehicle;

import com.badlogic.gdx.files.FileHandle;
import com.badlogic.gdx.utils.JsonReader;
import village.physics.PhysicsMaterial;

import java.util.LinkedHashMap;
import java.util.Map;

/** Wheel parameters keyed by the PhysicsMaterial ID returned by a Bullet ray. */
record RoadSurface(String id,String label,float longitudinal,float lateral,float sliding,float rolling,String sound) {
    static Map<String,RoadSurface> load(FileHandle path) {
        var result=new LinkedHashMap<String,RoadSurface>();
        for (var surface:new JsonReader().parse(path)) {
            var value=new RoadSurface(surface.name,surface.getString("label"),surface.getFloat("longitudinal"),
                surface.getFloat("lateral"),surface.getFloat("sliding"),surface.getFloat("rolling"),surface.getString("sound"));
            if (!(value.longitudinal>0 && value.lateral>0 && value.sliding>0 && value.sliding<=1 && value.rolling>=0)) {
                throw new IllegalArgumentException("Invalid tire response: "+value.id);
            }
            result.put(value.id,value);
        }
        return Map.copyOf(result);
    }

    static RoadSurface resolve(Map<String,RoadSurface> surfaces, PhysicsMaterial material) {
        var answer=surfaces.get(material.id());
        return answer!=null?answer:new RoadSurface(material.id(),material.id(),
            Math.max(.001f,material.friction()),Math.max(.001f,material.friction()),.72f,material.rolling(),"tarmac");
    }
}
