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
        root.addView(text("Qualità video",if(television)26f else 23f,white,true))
        root.addView(text(if(inPlayer)"Riprendi dallo stesso punto con un'altra qualità" else "Scegli la versione da riprodurre",if(television)17f else 14f,muted).apply{
            setPadding(0,dp(6),0,dp(14))
        })
        var selected=initialSelection.coerceIn(0,choices.size)
        val buttons=LinearLayout(activity).apply{orientation=LinearLayout.HORIZONTAL;setPadding(0,dp(14),0,0)}
        fun action(label:String,primary:Boolean)=Button(activity).apply{
            id=View.generateViewId();text=label;isAllCaps=false;textSize=if(television)19f else 16f
            minHeight=dp(52);minimumWidth=0;setPadding(dp(8),0,dp(8),0)
            fun paint(focus:Boolean){setTextColor(if(focus)Color.BLACK else white);background=surface(if(focus)white else if(primary)red else Color.rgb(54,54,62))}
            paint(false);setOnFocusChangeListener{_,focused->paint(focused)}
        }
        val play=action(if(inPlayer)"Cambia qualità" else "Riproduci",true);val back=action("Annulla",false)
        play.tag="quality_play";back.tag="quality_cancel"
        val scroll=ScrollView(activity).apply{isFillViewport=false;isFocusable=false;isVerticalScrollBarEnabled=true;isScrollbarFadingEnabled=false}
        val list=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
        scroll.addView(list)
        val labels=listOf("Standard")+choices.map{it.title}
        val detail=listOf(if(standardHeight>0)"Fino a ${standardHeight}p · sorgente abituale" else "Qualità automatica · sorgente abituale")+choices.map{it.detail}
        val connectionNotice=text("Serve una connessione veloce e stabile. Anche con una buona linea, la fonte torrent può essere lenta. Se non parte o si blocca spesso, l’app prova una qualità inferiore.",
            if(television)15f else 13f,muted).apply {
            setPadding(0,dp(8),0,dp(4))
            accessibilityLiveRegion=View.ACCESSIBILITY_LIVE_REGION_POLITE
        }
        val rows=mutableListOf<LinearLayout>();val radios=mutableListOf<RadioButton>()
        fun paintRows() {
            rows.forEachIndexed{i,row->
                row.background=surface(if(i==selected)Color.rgb(119,17,35) else Color.rgb(37,37,44),row.hasFocus())
                row.isSelected=i==selected;radios[i].isChecked=i==selected
                radios[i].jumpDrawablesToCurrentState()
                row.contentDescription=labels[i]+", "+detail[i]+if(i==selected)", selezionato" else ""
            }
            play.nextFocusUpId=rows[selected].id;back.nextFocusUpId=rows[selected].id
            connectionNotice.visibility=if(choices.getOrNull(selected-1)?.sources?.any{it.manifest=="torrent"}==true)
                View.VISIBLE else View.GONE
        }
        labels.forEachIndexed { index,label->
            val row=LinearLayout(activity).apply{
                tag="quality_row_$index"
                id=View.generateViewId();orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                isFocusable=true;isFocusableInTouchMode=false;isClickable=true;minimumHeight=dp(if(television)84 else 76)
                setPadding(dp(12),dp(10),dp(12),dp(10))
            }
            val radio=RadioButton(activity).apply{
                isFocusable=false;isClickable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                buttonTintList=ColorStateList.valueOf(white)
            }
            row.addView(radio,LinearLayout.LayoutParams(dp(40),dp(40)))
            val content=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL;setPadding(dp(8),0,0,0)}
            content.addView(text(label,if(television)21f else 18f,white,true))
            content.addView(text(detail[index],if(television)16f else 14f,muted).apply{setPadding(0,dp(4),0,0)})
            row.addView(content,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
            rows+=row;radios+=radio
            row.accessibilityDelegate=object:View.AccessibilityDelegate(){
                override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
                    super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.RadioButton"
                    info.isCheckable=true;info.isChecked=index==selected
                }
            }
            row.setOnClickListener{selected=index;paintRows();row.requestRectangleOnScreen(android.graphics.Rect(0,0,row.width,row.height),true)}
            row.setOnFocusChangeListener{_,_->paintRows()}
            list.addView(row,LinearLayout.LayoutParams(-1,-2).apply{bottomMargin=dp(8)})
        }
        val metrics=activity.resources.displayMetrics
        val rowHeight=dp(if(television)92 else 84)
        val hasTorrent=choices.any { choice -> choice.sources.any { it.manifest=="torrent" } }
        val available=(((viewportPx?.second ?: metrics.heightPixels)*.90f).toInt()-dp(if(hasTorrent)290 else 200)).coerceAtLeast(rowHeight)
        val height=minOf(rows.size,maxOf(1,available/rowHeight))*rowHeight
        root.addView(scroll,LinearLayout.LayoutParams(-1,height))
        if(height<rows.size*rowHeight)root.addView(text(if(television)"Altre qualità: scorri con ↑ ↓" else "Scorri per vedere le altre qualità ↓",if(television)14f else 12f,muted).apply{setPadding(0,dp(6),0,0)})
        root.addView(text("Qualità dichiarata dalle fonti",if(television)14f else 12f,muted).apply{setPadding(0,dp(8),0,0)})
        root.addView(connectionNotice)
        buttons.addView(play,LinearLayout.LayoutParams(0,dp(52),1f).apply{marginEnd=dp(10)})
        buttons.addView(back,LinearLayout.LayoutParams(0,dp(52),1f));root.addView(buttons)
        rows.forEachIndexed{i,row->
            row.nextFocusUpId=rows.getOrNull(i-1)?.id ?: row.id
            row.nextFocusDownId=rows.getOrNull(i+1)?.id ?: play.id
            row.nextFocusRightId=play.id;row.nextFocusLeftId=row.id
        }
        play.nextFocusRightId=back.id;back.nextFocusLeftId=play.id
        play.nextFocusLeftId=rows[0].id;back.nextFocusRightId=back.id
        play.nextFocusDownId=play.id;back.nextFocusDownId=back.id
        play.setOnClickListener{dialog.dismiss();confirm(selected)}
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
        dialog.window?.setLayout(minOf(((viewportPx?.first ?: metrics.widthPixels)*.92f).toInt(),dp(if(television)760 else 560)),ViewGroup.LayoutParams.WRAP_CONTENT)
        if(television)play.requestFocusFromTouch() else play.requestFocus()
        return dialog
    }
}
