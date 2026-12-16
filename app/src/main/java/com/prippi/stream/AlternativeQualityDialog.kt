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
        val config=activity.resources.configuration
        // The player requests landscape, but the selector may open before
        // Android has delivered the new configuration.
        val landscapePlayer=activity.requestedOrientation==android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        val compactTouch=!television && minOf(config.screenHeightDp,config.screenWidthDp) in 1..460 &&
            (landscapePlayer || config.orientation==android.content.res.Configuration.ORIENTATION_LANDSCAPE)
        val white=Color.WHITE
        val muted=if(television)Color.rgb(210,210,216) else Color.rgb(174,190,206)
        val accent=Color.rgb(164,218,255)
        fun surface(color:Int,border:Boolean=false)=GradientDrawable().apply{
            setColor(color);cornerRadius=dp(12).toFloat();if(border)setStroke(dp(3),white)
        }
        val dialog=Dialog(activity,android.R.style.Theme_Material_Dialog_NoActionBar).apply{
            setCanceledOnTouchOutside(false);setOnCancelListener{cancel()}
        }
        val root=object:LinearLayout(activity){
            override fun onMeasure(widthMeasureSpec:Int,heightMeasureSpec:Int){
                if(television){
                    super.onMeasure(widthMeasureSpec,heightMeasureSpec)
                    return
                }
                // Use the window's actual constraints after system bars/cutouts,
                // not an estimated height based on the number of sources.
                val mode=View.MeasureSpec.getMode(heightMeasureSpec)
                val height=View.MeasureSpec.getSize(heightMeasureSpec)
                val bounded=if(mode==View.MeasureSpec.AT_MOST)
                    View.MeasureSpec.makeMeasureSpec((height*.94f).toInt(),mode) else heightMeasureSpec
                super.onMeasure(widthMeasureSpec,bounded)
            }
        }.apply{
            orientation=LinearLayout.VERTICAL
            if(television)setPadding(dp(20),dp(20),dp(20),dp(16)) else setPadding(dp(16),dp(if(compactTouch)8 else 12),dp(16),dp(if(compactTouch)8 else 12))
            background=if(television)surface(Color.rgb(20,20,24)) else surface(Color.rgb(16,24,34)).apply{cornerRadius=dp(20).toFloat()}
        }
        fun text(value:String,size:Float,color:Int,bold:Boolean=false)=TextView(activity).apply{
            text=value;textSize=size;setTextColor(color);if(bold)setTypeface(null,Typeface.BOLD)
        }
        root.addView(text("Qualità video",if(television)21f else 18f,white,television).apply{
            if(!television){
                typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
                setPadding(dp(6),dp(2),0,dp(6))
            }
        })
        val order=AlternativeQualityPolicy.qualityOrder(listOf(standardHeight)+choices.map{it.height})
        var selected=order.indexOf(initialSelection).coerceAtLeast(0)
        val buttons=LinearLayout(activity).apply{orientation=LinearLayout.HORIZONTAL;setPadding(0,dp(if(television)14 else 8),0,0)}
        fun action(label:String,primary:Boolean)=Button(activity).apply{
            id=View.generateViewId();text=label;isAllCaps=false;textSize=if(television)16f else 15f
            minHeight=dp(if(television)52 else 48);minimumWidth=0;setPadding(dp(8),dp(if(television)0 else 4),dp(8),dp(if(television)0 else 4))
            if(!television){stateListAnimator=null;elevation=0f;letterSpacing=0f}
            fun paint(focus:Boolean){
                if(television){
                    setTextColor(if(focus)Color.BLACK else white)
                    background=surface(if(focus)white else if(primary)Color.rgb(185,15,37) else Color.rgb(54,54,62))
                }else{
                    setTextColor(if(focus || primary)Color.rgb(9,27,42) else muted)
                    val fill=if(focus)white else if(primary)accent else Color.TRANSPARENT
                    background=android.graphics.drawable.RippleDrawable(
                        ColorStateList.valueOf(0x337894AF),surface(fill),surface(white))
                }
            }
            paint(false);setOnFocusChangeListener{_,focused->paint(focused)}
        }
        val play=action(if(inPlayer)"Cambia qualità" else "Riproduci",true);val back=action("Annulla",false)
        play.tag="quality_play";back.tag="quality_cancel"
        val scroll=ScrollView(activity).apply{isFillViewport=false;isFocusable=false;isVerticalScrollBarEnabled=true;isScrollbarFadingEnabled=false}
        val list=LinearLayout(activity).apply{orientation=LinearLayout.VERTICAL}
        scroll.addView(list)
        if(!television && inPlayer && !compactTouch)list.addView(text("Riprendi dallo stesso punto",14f,muted).apply{
            setPadding(0,dp(4),0,dp(10))
        })
        val labels=order.map { id -> if(id==0)"Standard" else choices[id-1].let { choice ->
            if(choice.sources.any{it.manifest=="torrent"})
                choice.title+" · Fonte "+choices.take(id).count{it.height==choice.height && it.sources.any{s->s.manifest=="torrent"}}
            else choice.title
        } }
        val detail=order.map { id -> if(id==0) {
            if(standardHeight>0)"Fino a ${standardHeight}p · sorgente abituale" else "Qualità automatica · sorgente abituale"
        } else choices[id-1].let { choice -> if(choice.sources.any{it.manifest=="torrent"}) "P2P · "+choice.detail else choice.detail } }
        val connectionNotice=text(if(television) "P2P richiede una rete veloce. Se rallenta, proviamo un’altra fonte, poi riduciamo la qualità." else "Il P2P richiede una rete veloce. Se rallenta, proviamo un’altra fonte, poi riduciamo la qualità.",
            if(television)14f else 12f,muted).apply {
            if(television)setPadding(0,dp(8),0,dp(4)) else setPadding(dp(6),dp(5),dp(6),0)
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
                row.background=if(television)surface(if(i==selected)Color.rgb(119,17,35) else Color.rgb(37,37,44),row.hasFocus())
                    else surface(if(i==selected)Color.rgb(31,56,77) else Color.TRANSPARENT,row.hasFocus())
                if(!television)radios[i].buttonTintList=ColorStateList.valueOf(if(i==selected)accent else Color.rgb(130,150,168))
                row.isSelected=i==selected;radios[i].isChecked=i==selected
                radios[i].jumpDrawablesToCurrentState()
                row.contentDescription=labels[i]+", "+detail[i]+if(i==selected)", selezionato" else ""
            }
            play.nextFocusUpId=rows[selected].id;back.nextFocusUpId=rows[selected].id
            val p2p=choices.getOrNull(order[selected]-1)?.sources?.any{it.manifest=="torrent"}==true
            connectionNotice.visibility=if(!choices.any{it.sources.any{s->s.manifest=="torrent"}})View.GONE
                else if(p2p || !television)View.VISIBLE else View.INVISIBLE
            if(!television){
                connectionNotice.minLines=2
                connectionNotice.text=if(p2p)"Il P2P richiede una rete veloce. Se rallenta, proviamo un’altra fonte, poi riduciamo la qualità."
                    else if(inPlayer)"La riproduzione riprenderà dallo stesso punto."
                    else "Per una connessione lenta, scegli Standard."
            }
        }
        labels.forEachIndexed { index,label->
            val row=LinearLayout(activity).apply{
                tag="quality_row_${order[index]}"
                id=View.generateViewId();orientation=LinearLayout.HORIZONTAL;gravity=Gravity.CENTER_VERTICAL
                isFocusable=true;isFocusableInTouchMode=false;isClickable=true;minimumHeight=if(television)0 else dp(if(compactTouch)48 else 60)
                if(television || compactTouch)setPadding(dp(8),0,dp(12),0) else setPadding(dp(8),dp(6),dp(8),dp(6))
            }
            val radio=RadioButton(activity).apply{
                isFocusable=false;isClickable=false;importantForAccessibility=View.IMPORTANT_FOR_ACCESSIBILITY_NO
                buttonTintList=ColorStateList.valueOf(white)
            }
            if(!television){radio.scaleX=.83f;radio.scaleY=.83f}
            row.addView(radio,LinearLayout.LayoutParams(dp(if(television)40 else 32),dp(40)))
            val content=LinearLayout(activity).apply{
                orientation=if(television || compactTouch)LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
                gravity=Gravity.CENTER_VERTICAL
                setPadding(dp(8),0,0,0)
            }
            val choice=choices.getOrNull(order[index]-1)
            val duplicate=choice!=null && choices.count{it.height==choice.height}>1
            val shortLabel=if(choice==null)"Standard" else choice.title.substringBefore(" · ")+
                if(duplicate && "Fonte " in label)" · Fonte "+label.substringAfterLast("Fonte ") else ""
            val shortDetail=if(choice==null){
                if(standardHeight>0)"Fino a ${standardHeight}p" else "Automatica"
            }else listOfNotNull(
                choice.title.substringAfter(" · ","").takeIf{it.isNotBlank()},
                choice.detail.removePrefix("Gamma non indicata").removePrefix(" · ").takeIf{it.isNotBlank()}
            ).joinToString(" · ")
            val labelView=text(if(television)label else shortLabel,if(television)16f else 15f,white,television)
            if(!television)labelView.typeface=Typeface.create("sans-serif-medium",Typeface.NORMAL)
            if(compactTouch){
                content.addView(labelView,LinearLayout.LayoutParams(0,-2,.46f))
            }else content.addView(labelView)
            content.addView(text(if(television)detail[index] else shortDetail,if(television)14f else 13f,muted).apply{
                if(television){
                    gravity=Gravity.END
                    maxLines=1
                    ellipsize=android.text.TextUtils.TruncateAt.END
                    setPadding(dp(10),0,0,0)
                }else if(compactTouch){
                    gravity=Gravity.END
                    setPadding(dp(8),0,0,0)
                }else setPadding(0,dp(4),0,0)
            },if(compactTouch)LinearLayout.LayoutParams(0,-2,.54f) else LinearLayout.LayoutParams(-1,-2))
            row.addView(content,LinearLayout.LayoutParams(0,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
            rows+=row;radios+=radio
            row.accessibilityDelegate=object:View.AccessibilityDelegate(){
                override fun onInitializeAccessibilityNodeInfo(host:View,info:AccessibilityNodeInfo){
                    super.onInitializeAccessibilityNodeInfo(host,info);info.className="android.widget.RadioButton"
                    info.isCheckable=true;info.isChecked=index==selected
                }
            }
            row.setOnClickListener{
                selected=index
                paintRows()
                if(television)play.requestFocusFromTouch()
                else row.post {
                    if(selected==index){
                        row.requestRectangleOnScreen(android.graphics.Rect(0,0,row.width,row.height),true)
                    }
                }
            }
            row.setOnFocusChangeListener{_,_->paintRows()}
            if(columns==1) {
                list.addView(row,LinearLayout.LayoutParams(-1,if(television)pitch-dp(4) else -2).apply{bottomMargin=dp(if(television)4 else 0)})
            } else {
                if(index%2==0) list.addView(LinearLayout(activity).apply{weightSum=2f},LinearLayout.LayoutParams(-1,pitch))
                (list.getChildAt(index/2) as LinearLayout).addView(row,LinearLayout.LayoutParams(0,pitch-dp(4),1f).apply{marginEnd=dp(4)})
            }
        }
        if(television){
            val height=minOf(tvSpace.coerceAtLeast(pitch),lineCount*pitch)+dp(8)
            root.addView(scroll,LinearLayout.LayoutParams(-1,height))
            root.addView(connectionNotice)
        }else{
            // Only the scrolling body gives up height; buttons stay outside it.
            root.addView(scroll,LinearLayout.LayoutParams(-1,ViewGroup.LayoutParams.WRAP_CONTENT,1f))
            root.addView(connectionNotice)
        }
        val actionHeight=if(television)dp(52) else ViewGroup.LayoutParams.WRAP_CONTENT
        buttons.addView(play,LinearLayout.LayoutParams(0,actionHeight,1f).apply{marginEnd=dp(10)})
        buttons.addView(back,LinearLayout.LayoutParams(0,actionHeight,1f));root.addView(buttons)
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
        val screenWidth=viewportPx?.first ?: if(compactTouch)maxOf(metrics.widthPixels,metrics.heightPixels) else metrics.widthPixels
        dialog.window?.setLayout(minOf((screenWidth*.92f).toInt(),dp(if(columns==2)1000 else if(television)660 else if(compactTouch)436 else 480)),ViewGroup.LayoutParams.WRAP_CONTENT)
        if(television)play.requestFocusFromTouch() else play.requestFocus()
        return dialog
    }
}
