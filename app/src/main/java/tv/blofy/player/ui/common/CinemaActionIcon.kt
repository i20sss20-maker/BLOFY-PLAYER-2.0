package tv.blofy.player.ui.common

import android.graphics.*
import android.graphics.drawable.Drawable
import android.widget.Button
import android.view.Gravity

/** Crisp, font-independent action glyphs for Arabic, English and Android TV. */
internal object CinemaActionIcon {
    fun bind(button:Button,kind:String,label:String) {
        val d=button.resources.displayMetrics.density
        val primary=button.currentTextColor
        val icon=Glyph(kind,primary)
        val size=(23*d).toInt()
        icon.setBounds(0,0,size,size)
        button.text=""
        button.setCompoundDrawables(icon,null,null,null)
        button.compoundDrawablePadding=0
        button.gravity=Gravity.CENTER
        button.contentDescription=label
        if(android.os.Build.VERSION.SDK_INT>=26)button.tooltipText=label
        button.minWidth=(48*d).toInt()
        button.minimumWidth=(48*d).toInt()
        button.setPadding((12*d).toInt(),0,(12*d).toInt(),0)
    }
    private class Glyph(private val kind:String,color:Int):Drawable() {
        private val p=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color=color;strokeWidth=1.8f;strokeCap=Paint.Cap.ROUND;strokeJoin=Paint.Join.ROUND
        }
        override fun draw(c:Canvas) {
            c.save();c.translate(bounds.left.toFloat(),bounds.top.toFloat());c.scale(bounds.width()/24f,bounds.height()/24f)
            fun line(x:Float,y:Float,u:Float,v:Float){p.style=Paint.Style.STROKE;c.drawLine(x,y,u,v,p)}
            fun path(vararg xy:Float,fill:Boolean=false,closed:Boolean=false) {
                val q=Path();q.moveTo(xy[0],xy[1]);for(i in 2 until xy.size step 2)q.lineTo(xy[i],xy[i+1])
                if(closed)q.close();p.style=if(fill)Paint.Style.FILL else Paint.Style.STROKE;c.drawPath(q,p)
            }
            fun box(l:Float,t:Float,r:Float,b:Float) {p.style=Paint.Style.STROKE;c.drawRoundRect(l,t,r,b,2.4f,2.4f,p)}
            when(kind) {
                "play" -> path(8f,4f,21f,12f,8f,20f,fill=true,closed=true)
                "stop" -> box(6f, 6f, 18f, 18f)
                "trailer" -> {box(2.5f,5f,21.5f,19f);path(10f,8.5f,16f,12f,10f,15.5f,fill=true,closed=true)}
                "download" -> {line(12f,3f,12f,15f);path(7f,10f,12f,15f,17f,10f);path(4f,16f,4f,21f,20f,21f,20f,16f)}
                "restart" -> {p.style=Paint.Style.STROKE;c.drawArc(4f,4f,20f,20f,-135f,300f,false,p);path(3f,3f,3f,10f,10f,10f)}
                "episodes" -> {box(3f,3f,10f,10f);box(14f,3f,21f,10f);box(3f,14f,10f,21f);box(14f,14f,21f,21f)}
                "list","listed" -> {path(5f,3f,19f,3f,19f,21f,12f,16f,5f,21f,fill=kind=="listed",closed=true)}
                "translate" -> {line(3f,5f,13f,5f);line(8f,3f,8f,5f);path(5f,8f,7f,12f,12f,15f);path(12f,6f,9f,12f,3f,16f);path(13f,21f,17f,10f,21f,21f);line(15f,17f,19f,17f)}
                else -> {
                    val star=Path()
                    for(i in 0 until 10) {
                        val a=-Math.PI/2+i*Math.PI/5
                        val radius=if(i%2==0)10.0 else 4.5
                        val x=(12+kotlin.math.cos(a)*radius).toFloat();val y=(12+kotlin.math.sin(a)*radius).toFloat()
                        if(i==0)star.moveTo(x,y)else star.lineTo(x,y)
                    }
                    star.close();p.style=if(kind=="favorite_on")Paint.Style.FILL else Paint.Style.STROKE;c.drawPath(star,p)
                }
            }
            c.restore()
        }
        override fun setAlpha(alpha:Int){p.alpha=alpha;invalidateSelf()}
        override fun setColorFilter(filter:ColorFilter?){p.colorFilter=filter;invalidateSelf()}
        @Deprecated("Drawable opacity") override fun getOpacity()=PixelFormat.TRANSLUCENT
    }
}
