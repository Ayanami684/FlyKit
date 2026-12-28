package io.github.aiexile.flykit;

final class IconCrop {
    static int inset(int[] pixels,int size) {
        float r=size*.5f;
        double radius2=r*r;
        for (int y=0;y<size;y++) for (int x=0;x<size;x++) {
            if ((pixels[y*size+x]>>>24)>=248) continue;
            float dx=x+.5f-r, dy=y+.5f-r;
            radius2=Math.min(radius2,dx*dx+dy*dy);
        }
        // Leave logos with intentional interior transparency intact.
        if (radius2<.49*r*r || radius2>=r*r) return 0;
        return Math.min(size/6,(int)Math.ceil(r-Math.sqrt(radius2)+1.5));
    }
}
