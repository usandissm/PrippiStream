package com.prippi.stream

import android.app.Activity
import android.app.Dialog
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.*

/** Same touch/DPAD selector on phone, tablet and TV; no network or playback IO. */
object AlternativeQualityDialog {
    fun show(activity:Activity,television:Boolean,standardHeight:Int,choices:List<AlternativeQualityPolicy.Choice>,
             confirm:(Int)->Unit,cancel:()->Unit,viewportPx:Pair<Int,Int>?=null,
             initialSelection:Int=0,inPlayer:Boolean=false):Dialog {
        val density=activity.resources.displayMetrics.density
        fun dp(n:Int)=(n*density).toInt()
        val white=Color.WHITE;val muted=Color.rgb(210,210,216);val red=Color.rgb(185,15,37)
        fun surface(color:Int,border:Boolean=false)=GradientDrawable().apply{
            setColor(color);cornerRadius=dp(12).toFloat();if(border)setStroke(dp(3),white)
        }
        val dialog=Dialog(activity,android.R.style.Theme_Material_Dialog_NoActionBar).apply{
            setCanceledOnTouchOutside(false);setOnCancelListener{cancel()}
        }
        val root=LinearLayout(activity).apply{
            orientation=LinearLayout.VERTICAL;setPadding(dp(20),dp(20),dp(20),dp(16))
            background=surface(Color.rgb(20,20,24))
        }
        fun text(value:String,size:Float,color:Int,bold:Boolean=false)=TextView(activity).apply{
            text=value;textSize=size;setTextColor(color);if(bold)setTypeface(null,Typeface.BOLD)
        }
        root.addView(text("Qualità video",if(television)21f else 23f,white,true))
        if(!television)root.addView(text(if(inPlayer)"Riprendi dallo stesso punto con un'altra qualità" else "Scegli la versione da riprodurre",if(television)17f else 14f,muted).apply{
            setPadding(0,dp(6),0,dp(14))
        })
        val order=AlternativeQualityPolicy.qualityOrder(listOf(standardHeight)+choices.map{it.height})
        var selected=order.indexOf(initialSelection).coerceAtLeast(0)
        val buttons=LinearLayout(activity).apply{orientation=LinearLayout.HORIZONTAL;setPadding(0,dp(14),0,0)}
        fun action(label:String,primary:Boolean)=Button(activity).apply{
            id=View.generateViewId();text=label;isAllCaps=false;textSize=if(television)16f else 16f
            minHeight=dp(52);minimumWidth=0;setPadding(dp(8),0,dp(8),0)
            fun paint(focus:Boolean){setTextColor(if(focus)Color.BLACK else white);background=surface(if(focus)white else if(primary)red else Color.rgb(54,54,62))}
            paint(false);setOnFocusChangeListener{_,focused->paint(focused)}
        }
        val play=action(if(inPlayer)"Cambia qualità" else "Riproduci",true);val back=action("Annulla",false)
        play.tag="quality_play";back.tag="quality_cancel"
        val scroll=ScrollView(activity).apply{isFillViewport=false;isFocusable=false;isVerticalScrollBarEnabled=true;isScrollbarFadingEnabled=false}
        val list=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
        scroll.addView(list)
        val labels=order.map { id -> if(id==0)"Standard" else choices[id-1].let { choice ->
            if(choice.sources.any{it.manifest=="torrent"})
                choice.title+" · Fonte "+choices.take(id).count{it.height==choice.height && it.sources.any{s->s.manifest=="torrent"}}
            else choice.title
        } }
        val detail=order.map { id -> if(id==0) {
            if(standardHeight>0)"Fino a ${standardHeight}p · sorgente abituale" else "Qualità automatica · sorgente abituale"
        } else choices[id-1].let { choice -> if(choice.sources.any{it.manifest=="torrent"}) "P2P · "+choice.detail else choice.detail } }
        val connectionNotice=text(if(television) "P2P richiede una rete veloce. Se rallenta, proviamo un’altra fonte, poi riduciamo la qualità." else "Serve una connessione veloce e stabile. Se una fonte è lenta, l’app prova prima un’altra fonte alla stessa qualità, poi scende di risoluzione.",
            if(television)14f else 13f,muted).apply {
            setPadding(0,dp(8),0,dp(4))
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val metrics=activity.resources.displayMetrics
        val tvSpace=((viewportPx?.second ?: metrics.heightPixels)*.94f).toInt()-dp(200)
        val columns=if(television && order.size*dp(42)>tvSpace) 2 else 1
        val lineCount=(order.size+columns-1)/columns
        val pitch=if(television) (tvSpace/lineCount).coerceIn(dp(42),dp(54)) else dp(84)
        if(television) list.setPadding(0,dp(8),0,0)
        val rows=mutableListOf<LinearLayout>();val radios=mutableListOf<RadioButton>()
        fun paintRows() {
            rows.forEachIndexed{i,row->
                row.background=surface(if(i==selected)Color.rgb(119,17,35) else Color.rgb(37,37,44),row.hasFocus())
                row.isSelected=i==selected;radios[i].isChecked=i==selected
                radios[i].jumpDrawablesToCurrentState()
                row.contentDescription=labels[i]+", "+detail[i]+if(i==selected)", selezionato" else ""
            }
            play.nextFocusUpId=rows[selected].id;back.nextFocusUpId=rows[selected].id
            connectionNotice.visibility=if(choices.getOrNull(order[selected]-1)?.sources?.any{it.manifest=="torrent"}==true)
                View.VISIBLE else if(television && choices.any{it.sources.any{s->s.manifest=="torrent"}}) View.INVISIBLE else View.GONE
        }
        labels.forEachIndexed { index,label->
            val row=LinearLayout(activity).apply{
                tag="quality_row_${order[index]}"
                id=View.generateViewId();orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                isFocusable=true;isFocusableInTouchMode=false;isClickable=true;minimumHeight=if(television)0 else dp(76)
                if(television)setPadding(dp(8),0,dp(12),0) else setPadding(dp(12),dp(10),dp(12),dp(10))
            }
            val radio=RadioButton(activity).apply{
                isFocusable=false;isClickable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                buttonTintList=ColorStateList.valueOf(white)
            }
            row.addView(radio,LinearLayout.LayoutParams(dp(40),dp(40)))
            val content=LinearLayout(activity).apply{
                orientation=if(television)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(8),0,0,0)
            }
            content.addView(text(label,if(television)16f else 18f,white,true))
            content.addView(text(detail[index],14f,muted).apply{
                if(television){
                    gravity=Gravity.END
                    maxLines=1
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    setPadding(dp(10),0,0,0)
                } else setPadding(0,dp(4),0,0)
            },LinearLayout.LayoutParams(-1,-2))
            row.addView(content,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
            rows+=row;radios+=radio
            row.accessibilityDelegate=object:View.AccessibilityDelegate(){
                override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
                    super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.RadioButton"
                    info.isCheckable=true;info.isChecked=index==selected
                }
            }
            row.setOnClickListener{selected=index;paintRows();if(television)play.requestFocusFromTouch() else row.requestRectangleOnScreen(android.graphics.Rect(0,0,row.width,row.height),true)}
            row.setOnFocusChangeListener{_,_->paintRows()}
            if(columns==1) {
                list.addView(row,LinearLayout.LayoutParams(-1,if(television)pitch-dp(4) else -2).apply{bottomMargin=dp(if(television)4 else 8)})
            } else {
                if(index%2==0) list.addView(LinearLayout(activity).apply{weightSum=2f},LinearLayout.LayoutParams(-1,pitch))
                (list.getChildAt(index/2) as LinearLayout).addView(row,LinearLayout.LayoutParams(0,pitch-dp(4),1f).apply{marginEnd=dp(4)})
            }
        }
        val rowHeight=dp(84)
        val hasTorrent=choices.any { choice -> choice.sources.any { it.manifest=="torrent" } }
        val available=(((viewportPx?.second ?: metrics.heightPixels)*.90f).toInt()-dp(if(hasTorrent)290 else 200)).coerceAtLeast(rowHeight)
        val height=if(television) minOf(tvSpace.coerceAtLeast(pitch),lineCount*pitch)+dp(8) else minOf(rows.size,maxOf(1,available/rowHeight))*rowHeight
        root.addView(scroll,LinearLayout.LayoutParams(-1,height))
        if(!television && height<rows.size*rowHeight)root.addView(text(if(television)"Altre qualità: scorri con ↑ ↓" else "Scorri per vedere le altre qualità ↓",if(television)14f else 12f,muted).apply{setPadding(0,dp(6),0,0)})
        if(!television)root.addView(text("Qualità dichiarata dalle fonti",if(television)14f else 12f,muted).apply{setPadding(0,dp(8),0,0)})
        root.addView(connectionNotice)
        buttons.addView(play,LinearLayout.LayoutParams(0,dp(52),1f).apply{marginEnd=dp(10)})
        buttons.addView(back,LinearLayout.LayoutParams(0,dp(52),1f));root.addView(buttons)
        rows.forEachIndexed{i,row->
            row.nextFocusUpId=rows.getOrNull(i-columns)?.id ?: row.id
            row.nextFocusDownId=rows.getOrNull(i+columns)?.id ?: play.id
            row.nextFocusRightId=if(columns==2 && i%2==0) rows.getOrNull(i+1)?.id ?: play.id else play.id
            row.nextFocusLeftId=if(columns==2 && i%2==1) rows[i-1].id else row.id
        }
        play.nextFocusRightId=back.id;back.nextFocusLeftId=play.id
        play.nextFocusLeftId=rows[0].id;back.nextFocusRightId=back.id
        play.nextFocusDownId=play.id;back.nextFocusDownId=back.id
        play.setOnClickListener{dialog.dismiss();confirm(order[selected])}
        back.setOnClickListener{dialog.cancel()}
        paintRows();dialog.setContentView(root)
        var initialFocusApplied=false
        root.viewTreeObserver.addOnWindowFocusChangeListener{focused->
            if(focused && !initialFocusApplied) {
                initialFocusApplied=true
                if(television)play.requestFocusFromTouch() else play.requestFocus()
            }
        }
        dialog.window?.apply{
            setBackgroundDrawableResource(android.R.color.transparent)
            addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            attributes=attributes.apply{dimAmount=.72f}
        }
        dialog.show()
        dialog.window?.setLayout(minOf(((viewportPx?.first ?: metrics.widthPixels)*.92f).toInt(),dp(if(columns==2)1000 else if(television)660 else 560)),ViewGroup.LayoutParams.WRAP_CONTENT)
        if(television)play.requestFocusFromTouch() else play.requestFocus()
        return dialog
    }
}
